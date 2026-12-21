package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.db.PlayEventEntity
import de.yurtemre.sonora.shared.db.SongCueEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.library.cue.CuePoints
import de.yurtemre.sonora.shared.library.cue.CueRange
import de.yurtemre.sonora.shared.library.cue.CueSuggestions
import de.yurtemre.sonora.shared.repo.api.CueAccept
import de.yurtemre.sonora.shared.repo.api.CueSubject
import de.yurtemre.sonora.shared.repo.impl.CueRepositoryImpl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull

class CueRepositoryTest {
    private fun newDb() = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
        .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()

    @Test fun setReadAndClearAUserCue() = runBlocking {
        val db = newDb()
        try {
            val repo = CueRepositoryImpl(db)
            repo.setUserCue(1, "/m/1.mp3", CueRange(12_000, 150_000))
            repo.setUserCue(2, "/m/2.mp3", CueRange(5_000, null))
            assertEquals(mapOf(1L to CueRange(12_000, 150_000), 2L to CueRange(5_000, null)), repo.userCues.first())
            assertEquals(mapOf(2L to CueRange(5_000, null)), repo.userCues(listOf(2, 3)))
            repo.setUserCue(1, "/m/1.mp3", null)
            assertEquals(setOf(2L), repo.userCues.first().keys)
        } finally { db.close() }
    }

    @Test fun anEmptyRangeStoresNothing() = runBlocking {
        val db = newDb()
        try {
            val repo = CueRepositoryImpl(db)
            repo.setUserCue(1, "/m/1.mp3", CueRange(0, null))
            assertEquals(emptyMap(), repo.userCues.first())
        } finally { db.close() }
    }

    @Test fun suggestedCuesNeverClipPlayback() = runBlocking {
        val db = newDb()
        try {
            db.cueDao().upsert(SongCueEntity(1, "/m/1.mp3", 9_000, null, "suggested"))
            val repo = CueRepositoryImpl(db)
            assertEquals(emptyMap(), repo.userCues.first())
            assertEquals(emptyMap(), repo.userCues(listOf(1)))
        } finally { db.close() }
    }

    @Test fun clearAllRemovesEveryCue() = runBlocking {
        val db = newDb()
        try {
            val repo = CueRepositoryImpl(db)
            repo.setUserCue(1, "/m/1.mp3", CueRange(2_000, null))
            repo.clearAll()
            assertEquals(emptyMap(), repo.userCues.first())
        } finally { db.close() }
    }

    private suspend fun skips(db: SonoraDatabase, songId: Long, vararg positions: Long) = positions.forEach {
        db.playEventDao().insert(PlayEventEntity(songId = songId, startedAtMs = 1, endedAtMs = 2, playedMs = it, endPositionMs = it, reason = 1))
    }

    @Test fun skipsSuggestThenAcceptBecomesAUserCue() = runBlocking {
        val db = newDb()
        try {
            val repo = CueRepositoryImpl(db)
            skips(db, 1, 9_000, 10_000, 11_000)
            assertEquals(10_000L, repo.suggestedStart(1, "/m/1.mp3", 200_000))
            assertEquals(emptyMap(), repo.userCues.first())
            repo.acceptSuggestion(1, "/m/1.mp3")
            assertEquals(mapOf(1L to CueRange(10_000, null)), repo.userCues.first())
            assertNull(repo.suggestedStart(1, "/m/1.mp3", 200_000))
        } finally { db.close() }
    }

    @Test fun dismissedSuggestionIsNotSuggestedAgain() = runBlocking {
        val db = newDb()
        try {
            val repo = CueRepositoryImpl(db)
            skips(db, 1, 9_000, 10_000, 11_000)
            repo.suggestedStart(1, "/m/1.mp3", 200_000)
            repo.dismissSuggestion(1, "/m/1.mp3")
            assertNull(repo.suggestedStart(1, "/m/1.mp3", 200_000))
            assertEquals(emptyMap(), repo.userCues.first())
        } finally { db.close() }
    }

    @Test fun aUserCueIsNeverOverridden() = runBlocking {
        val db = newDb()
        try {
            val repo = CueRepositoryImpl(db)
            repo.setUserCue(1, "/m/1.mp3", CueRange(3_000, null))
            skips(db, 1, 9_000, 10_000, 11_000)
            assertNull(repo.suggestedStart(1, "/m/1.mp3", 200_000))
            assertEquals(mapOf(1L to CueRange(3_000, null)), repo.userCues.first())
        } finally { db.close() }
    }

    private fun subject(id: Long, durationMs: Long = 200_000) = CueSubject(id, "/m/$id.mp3", durationMs)

    @Test fun bulkSuggestionsPickTheRightSongs() = runBlocking {
        val db = newDb()
        try {
            val repo = CueRepositoryImpl(db)
            skips(db, 1, 9_000, 10_000, 11_000) // hit
            skips(db, 2, 9_000, 30_000, 60_000) // scattered: no hit
            skips(db, 3, 20_000, 21_000, 22_000) // user cue: excluded
            skips(db, 4, 5_000, 5_500, 6_000) // dismissed: excluded
            skips(db, 5, 9_000, 10_000, 11_000) // not in the library list: ignored
            skips(db, 6, 150_000, 150_500, 151_000) // past the first 20%: no hit
            repo.setUserCue(3, "/m/3.mp3", CueRange(2_000, null))
            assertEquals(5_500L, repo.suggestedStart(4, "/m/4.mp3", 200_000))
            repo.dismissSuggestion(4, "/m/4.mp3")
            val got = repo.suggestedStarts(listOf(subject(1), subject(2), subject(3), subject(4), subject(6), subject(-7)))
            assertEquals(mapOf(1L to 10_000L), got)
            // The hit is stored like the Song info sheet's, so the sheet shows the same suggestion and Dismiss works.
            assertEquals(10_000L, repo.suggestedStart(1, "/m/1.mp3", 200_000))
            assertEquals(mapOf(1L to 10_000L), repo.suggestedStarts(listOf(subject(1))))
            repo.dismissSuggestion(1, "/m/1.mp3")
            assertEquals(emptyMap(), repo.suggestedStarts(listOf(subject(1))))
        } finally { db.close() }
    }

    @Test fun bulkSuggestionsKeepAStoredSuggestionAndCapEvents() = runBlocking {
        val db = newDb()
        try {
            db.cueDao().upsert(SongCueEntity(8, "/m/8.mp3", 7_000, null, "suggested"))
            // Only the newest MAX_EVENTS count: three old skips at 10 s are pushed out by newer scattered ones.
            skips(db, 9, 9_000, 10_000, 11_000)
            skips(db, 9, *LongArray(CueSuggestions.MAX_EVENTS) { 100_000L + it * 5_000L })
            val got = CueRepositoryImpl(db).suggestedStarts(listOf(subject(8), subject(9, 10_000_000)))
            assertEquals(mapOf(8L to 7_000L), got)
        } finally { db.close() }
    }

    @Test fun acceptWithANudgedStartStoresThatStart() = runBlocking {
        val db = newDb()
        try {
            val repo = CueRepositoryImpl(db)
            skips(db, 1, 9_000, 10_000, 11_000)
            val start = repo.suggestedStarts(listOf(subject(1))).getValue(1)
            val nudged = CuePoints.nudgedStart(start, 2_000, 200_000)
            assertTrue(repo.acceptSuggestion(1, "/m/1.mp3", nudged))
            assertEquals(mapOf(1L to CueRange(12_000, null)), repo.userCues.first())
            // Accepted once: a second accept (the other screen) does nothing.
            assertFalse(repo.acceptSuggestion(1, "/m/1.mp3", 4_000))
            assertEquals(mapOf(1L to CueRange(12_000, null)), repo.userCues.first())
            assertEquals(emptyMap(), repo.suggestedStarts(listOf(subject(1))))
        } finally { db.close() }
    }

    @Test fun acceptAllMarkedUsesEachRowsStart() = runBlocking {
        val db = newDb()
        try {
            val repo = CueRepositoryImpl(db)
            skips(db, 1, 9_000, 10_000, 11_000)
            skips(db, 2, 20_000, 21_000, 22_000)
            skips(db, 3, 5_000, 5_500, 6_000)
            assertEquals(setOf(1L, 2L, 3L), repo.suggestedStarts(listOf(subject(1), subject(2), subject(3))).keys)
            repo.dismissSuggestion(3, "/m/3.mp3")
            val accepted = repo.acceptSuggestions(
                listOf(CueAccept(1, "/m/1.mp3", 8_000), CueAccept(2, "/m/2.mp3", 21_000), CueAccept(3, "/m/3.mp3", 5_500)),
            )
            assertEquals(setOf(1L, 2L), accepted)
            assertEquals(mapOf(1L to CueRange(8_000, null), 2L to CueRange(21_000, null)), repo.userCues.first())
        } finally { db.close() }
    }
}

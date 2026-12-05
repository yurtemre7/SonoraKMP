package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.db.PlayEventEntity
import de.yurtemre.sonora.shared.db.SongCueEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.library.cue.CueRange
import de.yurtemre.sonora.shared.repo.impl.CueRepositoryImpl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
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
}

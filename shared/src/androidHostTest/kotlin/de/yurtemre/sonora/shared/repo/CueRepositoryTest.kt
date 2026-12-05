package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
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
}

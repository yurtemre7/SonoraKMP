package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.db.SongEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.library.notes.LinerNotes
import de.yurtemre.sonora.shared.repo.impl.LinerNoteRepositoryImpl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinerNoteRepositoryTest {
    private fun newDb() = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
        .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()

    @Test fun addsReadsOrdersEditsAndDeletes() = runBlocking {
        val db = newDb()
        try {
            val repo = LinerNoteRepositoryImpl(db)
            val b = repo.add(1, "/m/1.mp3", 90_000, "  second  ", 200_000, nowMs = 10)!!
            val a = repo.add(1, "/m/1.mp3", 5_000, "first", 200_000, nowMs = 11)!!
            repo.add(2, "/m/2.mp3", 1_000, "other song", 100_000, nowMs = 12)
            val notes = repo.notes(1).first()
            assertEquals(listOf(a, b), notes.map { it.id })
            assertEquals("second", notes.last().text)
            assertEquals(10L, notes.last().createdAtMs)
            assertTrue(repo.update(a, 120_000, "moved", 200_000))
            assertEquals(listOf(b, a), repo.notes(1).first().map { it.id })
            repo.delete(b)
            assertEquals(listOf(a), repo.notes(1).first().map { it.id })
            assertEquals(1, repo.notes(2).first().size)
        } finally { db.close() }
    }

    @Test fun invalidInputStoresNothing() = runBlocking {
        val db = newDb()
        try {
            val repo = LinerNoteRepositoryImpl(db)
            assertNull(repo.add(1, "/m/1.mp3", 0, "   ", 1000, 1))
            assertNull(repo.add(1, "/m/1.mp3", 0, "x".repeat(LinerNotes.MAX_TEXT + 1), 1000, 1))
            val id = repo.add(1, "/m/1.mp3", 5_000, "ok", 1000, 1)!!
            assertEquals(1_000L, repo.notes(1).first().single().positionMs) // clamped into the file
            assertEquals(false, repo.update(id, 0, "", 1000))
            assertEquals(false, repo.update(id + 99, 0, "x", 1000))
            assertEquals("ok", repo.notes(1).first().single().text)
        } finally { db.close() }
    }

    @Test fun aSongHoldsAtMostTheCap() = runBlocking {
        val db = newDb()
        try {
            val repo = LinerNoteRepositoryImpl(db)
            repeat(LinerNotes.MAX_PER_SONG) { assertNotNull(repo.add(1, "/m/1.mp3", it * 10L, "n$it", 0, 1)) }
            assertNull(repo.add(1, "/m/1.mp3", 0, "one too many", 0, 1))
            assertEquals(LinerNotes.MAX_PER_SONG, repo.notes(1).first().size)
        } finally { db.close() }
    }

    @Test fun notesFollowTheFileThroughARescan() = runBlocking {
        val db = newDb()
        try {
            val repo = LinerNoteRepositoryImpl(db)
            repo.add(1, "/m/1.mp3", 5_000, "keep me", 100_000, 1)
            db.songDao().upsertAll(
                listOf(SongEntity(id = 100, title = "S", artist = "A", album = "B", durationMs = 100_000, filePath = "/m/1.mp3")),
            )
            db.relinkDao().relinkAll()
            assertEquals(emptyList(), repo.notes(1).first())
            assertEquals("keep me", repo.notes(100).first().single().text)
        } finally { db.close() }
    }

    @Test fun clearAllRemovesEveryNote() = runBlocking {
        val db = newDb()
        try {
            val repo = LinerNoteRepositoryImpl(db)
            repo.add(1, "/m/1.mp3", 5_000, "a", 100_000, 1)
            repo.add(2, "/m/2.mp3", 5_000, "b", 100_000, 1)
            repo.clearAll()
            assertEquals(emptyList(), repo.notes(1).first() + repo.notes(2).first())
        } finally { db.close() }
    }
}

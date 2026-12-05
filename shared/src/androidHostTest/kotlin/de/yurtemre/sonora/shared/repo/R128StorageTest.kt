package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.audio.replaygain.ByteArraySource
import de.yurtemre.sonora.shared.db.SongEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.LibraryScanner
import de.yurtemre.sonora.shared.repo.api.ScanResult
import de.yurtemre.sonora.shared.repo.impl.LibraryPlatform
import de.yurtemre.sonora.shared.repo.impl.LibraryRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.LibrarySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class R128StorageTest {
    private fun newDb() = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
        .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()

    private fun song(id: Long, mtime: Long = 100, size: Long = 5_000) =
        Song(id, "t$id", "a", "b", 1, "/m/$id.mp3", lastModifiedMs = mtime, fileSize = size)

    private fun entity(id: Long) = SongEntity(
        id = id, title = "t$id", artist = "a", album = "b", durationMs = 1, filePath = "/m/$id.mp3",
        lastModifiedMs = 100, fileSize = 5_000,
    )

    @Test fun pendingQueryOnlyListsUntaggedNeverScannedSongs() = runBlocking {
        val db = newDb()
        try {
            val dao = db.songDao()
            dao.upsertAll(listOf(1L, 2L, 3L, 4L).map { entity(it) })
            // 1 untagged + scanned, 2 tagged, 3 not yet read by the tag scan, 4 untagged but already failed.
            dao.updateReplayGain(1, "/m/1.mp3", null, null, null, null, true)
            dao.updateReplayGain(2, "/m/2.mp3", -6.0, null, null, null, true)
            dao.updateReplayGain(4, "/m/4.mp3", null, null, null, null, true)
            dao.writeR128Result(4, "/m/4.mp3", 5_000, 100, null, null, 0, R128Info.STATE_FAILED, "5000:100")
            assertEquals(listOf(1L), dao.getPendingR128(10).map { it.id })
            assertEquals(1, dao.countPendingR128())
        } finally { db.close() }
    }

    @Test fun staleWriteIsDroppedWhenFileChanged() = runBlocking {
        val db = newDb()
        try {
            val dao = db.songDao()
            dao.upsertAll(listOf(entity(1)))
            // The decode began on size 4000 but the row now describes size 5000: the result is for another file.
            assertEquals(0, dao.writeR128Result(1, "/m/1.mp3", 4_000, 100, -10.0, 0.5, 10, 1, "4000:100"))
            assertEquals(0, dao.getById(1)!!.r128State)
            assertEquals(1, dao.writeR128Result(1, "/m/1.mp3", 5_000, 100, -10.0, 0.5, 10, 1, "5000:100"))
            assertEquals("5000:100", dao.getById(1)!!.r128FileSig)
        } finally { db.close() }
    }

    @Test fun resetClearsOnlyWhenSignatureDiffers() = runBlocking {
        val db = newDb()
        try {
            val dao = db.songDao()
            dao.upsertAll(listOf(entity(1)))
            dao.writeR128Result(1, "/m/1.mp3", 5_000, 100, -10.0, 0.5, 10, 1, "5000:100")
            assertEquals(0, dao.resetR128IfFileChanged(1, "5000:100"))
            assertEquals(1, dao.getById(1)!!.r128State)
            assertEquals(1, dao.resetR128IfFileChanged(1, "5000:200"))
            val row = dao.getById(1)!!
            assertEquals(0, row.r128State)
            assertNull(row.r128TrackLufs)
            assertNull(row.r128FileSig)
        } finally { db.close() }
    }

    @Test fun rescanKeepsValuesWhileFileUnchangedAndDropsThemWhenItChanges() = runBlocking {
        val db = newDb()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        var next = listOf(song(1), song(2))
        val scanner = object : LibraryScanner {
            override suspend fun scan(folderPath: String?, folderUri: String?, cached: List<Song>) = ScanResult(next, emptyMap())
        }
        val settings = object : LibrarySettings {
            override suspend fun scanFolder() = null to null
            override suspend fun lastSyncMs(): Long? = null
            override suspend fun postponeUntilMs() = 0L
            override suspend fun colorlessPaths() = emptySet<String>()
            override suspend fun recordSync(timestampMs: Long, durationMs: Long) {}
            override suspend fun setPostponeUntil(ms: Long) {}
            override suspend fun addColorless(paths: Set<String>) {}
        }
        val repo = LibraryRepositoryImpl(db, scanner, settings,
            LibraryPlatform({ ByteArraySource(ByteArray(0)) }, { null }), Clock { 5_000 }, scope)
        try {
            repo.sync()
            val dao = db.songDao()
            dao.writeR128Result(1, "/m/1.mp3", 5_000, 100, -12.0, 0.8, 50, 1, "5000:100")
            dao.writeR128Result(2, "/m/2.mp3", 5_000, 100, -9.0, 0.7, 40, 1, "5000:100")

            repo.sync() // nothing changed
            assertEquals(-12.0, dao.getById(1)!!.r128TrackLufs)
            assertEquals(50, dao.getById(1)!!.r128Blocks)

            next = listOf(song(1), song(2, mtime = 999)) // song 2 was rewritten
            repo.sync()
            assertEquals(1, dao.getById(1)!!.r128State)
            assertEquals(-12.0, dao.getById(1)!!.r128TrackLufs)
            val two = dao.getById(2)!!
            assertEquals(0, two.r128State)
            assertNull(two.r128TrackLufs)
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin(); db.close()
        }
    }
}

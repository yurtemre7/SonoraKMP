package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.db.ScanCounts
import de.yurtemre.sonora.shared.audio.replaygain.ByteArraySource
import de.yurtemre.sonora.shared.db.DaoLoudnessStore
import de.yurtemre.sonora.shared.db.SongEntity
import de.yurtemre.sonora.shared.db.SongShapeEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.db.toModel
import de.yurtemre.sonora.shared.library.PodcastRule
import de.yurtemre.sonora.shared.model.AnalysisInfo
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongMoment
import de.yurtemre.sonora.shared.model.SongShape
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.LibraryScanner
import de.yurtemre.sonora.shared.repo.api.ScanResult
import de.yurtemre.sonora.shared.repo.impl.LibraryPlatform
import de.yurtemre.sonora.shared.repo.impl.LibraryRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.LibrarySettings
import de.yurtemre.sonora.shared.repo.impl.SongShapeRepositoryImpl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking

class R128StorageTest {
    private fun newDb() = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
        .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()

    private fun song(id: Long, mtime: Long = 100, size: Long = 5_000) =
        Song(id, "t$id", "a", "b", 1, "/m/$id.mp3", lastModifiedMs = mtime, fileSize = size)

    private fun entity(id: Long) = SongEntity(
        id = id, title = "t$id", artist = "a", album = "b", durationMs = 1, filePath = "/m/$id.mp3",
        lastModifiedMs = 100, fileSize = 5_000,
    )

    @Test fun aSongAnalysedBeforeShapesExistedIsPendingUntilItHasOneAndAStaleOneIsNotShown() = runBlocking {
        val db = newDb()
        try {
            val dao = db.songDao()
            dao.upsertAll(listOf(entity(1).copy(rgScanned = true, r128State = 1, analysisState = 1, bpm = 120.0)))
            val store = DaoLoudnessStore(dao, db.songShapeDao())
            val song = store.pending(10).single()
            assertEquals(setOf(1L), store.withoutShape(listOf(song)))
            val moments = listOf(SongMoment(60_000, SongMoment.Kind.Drop), SongMoment(90_000, SongMoment.Kind.Break))
            store.writeShape(song, SongShape(moments, 120_000, byteArrayOf(1, 2, 3)))
            assertEquals(emptyList(), store.pending(10))
            assertEquals(emptySet(), store.withoutShape(listOf(song)))

            val shapes = SongShapeRepositoryImpl(db, flowOf(PodcastRule()))
            assertEquals(moments, shapes.shape(song).first()!!.moments)
            assertNull(shapes.shape(song.copy(fileSize = 1)).first()) // the file changed since
            val podcast = SongShapeRepositoryImpl(db, flowOf(PodcastRule(mapOf(song.filePath to true))))
            assertEquals(emptyList(), podcast.shape(song).first()!!.moments)

            // What the user says wins, and counts for a song that was not analysed as well.
            shapes.setDrop(song, 60_500, false)
            shapes.setDrop(song, 30_000, true)
            val corrected = listOf(30_000L to SongMoment.Kind.Drop, 60_000L to SongMoment.Kind.Rise, 90_000L to SongMoment.Kind.Break)
            assertEquals(corrected, shapes.shape(song).first()!!.moments.map { it.positionMs to it.kind })
            assertEquals(listOf(30_000L), shapes.shape(song.copy(fileSize = 1)).first()!!.moments.map { it.positionMs })
            assertEquals(emptyList(), podcast.shape(song).first()!!.moments)
            shapes.clearMarks()
            assertEquals(moments, shapes.shape(song).first()!!.moments)

            db.relinkDao().remapPath("/m/1.mp3", "/m/new.mp3")
            assertEquals(listOf("/m/new.mp3"), db.songShapeDao().known(listOf("/m/1.mp3", "/m/new.mp3")))
            dao.deleteByIds(listOf(1))
            db.songShapeDao().deleteOrphans()
            assertEquals(emptyList(), db.songShapeDao().known(listOf("/m/new.mp3")))
        } finally {
            db.close()
        }
    }

    @Test fun anotherLookIsTakenAtOldSparseFailedAndEditedSongs() = runBlocking {
        val db = newDb()
        try {
            val dao = db.songDao()
            val store = DaoLoudnessStore(dao, db.songShapeDao())
            dao.upsertAll((1L..5L).map { entity(it).copy(rgScanned = true, r128State = 1, analysisState = 1) })
            suspend fun old(id: Long, moments: String, sig: String = "5000:100", bands: ByteArray? = byteArrayOf(1, 2, 3)) =
                db.songShapeDao().upsert(SongShapeEntity("/m/$id.mp3", sig, moments, 120_000, bands))
            old(1, "") // found nothing, before small changes counted
            old(2, "p1000,d60000,b90000") // enough
            old(3, "", bands = null) // could not be read
            old(4, "p1000,d60000,b90000", sig = "4000:90") // the file was edited since
            store.writeShape(song(5), SongShape(emptyList(), 120_000, byteArrayOf(1, 2, 3))) // really has none
            assertEquals(listOf(1L), store.pending(10).map { it.id })
            assertEquals(1, dao.countPendingAnalysis())
            assertEquals(listOf(1L, 3L, 4L), (1L..5L).filter { store.wantsShape(song(it)) })
            assertEquals(emptyList(), SongShapeRepositoryImpl(db, flowOf(PodcastRule())).shape(song(5)).first()!!.moments)
        } finally { db.close() }
    }

    @Test fun failedSongsCanBeRetriedAndStartingOverKeepsWhatIsKnownUntilThen() = runBlocking {
        val db = newDb()
        try {
            val dao = db.songDao()
            val store = DaoLoudnessStore(dao, db.songShapeDao())
            val readable = SongShape(listOf(SongMoment(60_000, SongMoment.Kind.Drop)), 120_000, byteArrayOf(1, 2, 3))
            val done = entity(1).copy(rgScanned = true, r128State = 1, r128TrackLufs = -9.0, analysisState = 1, energy = 0.5)
            dao.upsertAll(listOf(done, done.copy(id = 2, filePath = "/m/2.mp3", analysisState = 2, r128State = 2), done.copy(id = 3, filePath = "/m/3.mp3"), entity(4)))
            store.writeShape(song(1), readable)
            store.writeShape(song(2), SongShape.Unreadable)
            store.writeShape(song(3), SongShape.Unreadable)
            // 4 waits for its tags to be read.
            assertEquals(ScanCounts(total = 4, waiting = 1, failed = 2), dao.observeScanCounts().first().copy(waitingMs = 0))

            dao.retryFailedScans()
            assertEquals(ScanCounts(4, waiting = 3, failed = 0), dao.observeScanCounts().first().copy(waitingMs = 0))
            assertEquals(listOf(2L, 3L), store.pending(10).map { it.id })
            assertEquals(3 * done.durationMs, dao.observeScanCounts().first().waitingMs)

            repeat(2) { dao.restartScan() }
            assertEquals(ScanCounts(4, waiting = 4, failed = 0), dao.observeScanCounts().first().copy(waitingMs = 0))
            val waiting = dao.getById(1)!!
            assertEquals(listOf<Any?>(1, -9.0, 0.5), listOf(waiting.r128State, waiting.r128TrackLufs, waiting.energy))
            assertEquals(readable.moments, SongShapeRepositoryImpl(db, flowOf(PodcastRule())).shape(song(1)).first()!!.moments)
            assertEquals(setOf(1L), store.withoutShape(listOf(song(1))))
            store.writeShape(song(1), readable)
            assertEquals(1, dao.observeScanCounts().first().done)
        } finally { db.close() }
    }

    @Test fun pendingQueryListsSongsWithAnythingLeftToCompute() = runBlocking {
        val db = newDb()
        try {
            val dao = db.songDao()
            dao.upsertAll(listOf(1L, 2L, 3L, 4L).map { entity(it) })
            for (id in 1..4) db.songShapeDao().upsert(SongShapeEntity("/m/$id.mp3", null, "", 0, null))
            // 1 untagged + scanned, 2 tagged, 3 not yet read by the tag scan, 4 untagged but already failed.
            dao.updateReplayGain(1, "/m/1.mp3", null, null, null, null, true)
            dao.updateReplayGain(2, "/m/2.mp3", -6.0, null, null, null, true)
            dao.updateReplayGain(4, "/m/4.mp3", null, null, null, null, true)
            dao.writeR128Result(4, "/m/4.mp3", 5_000, 100, null, null, 0, R128Info.STATE_FAILED, "5000:100")
            dao.writeAnalysisResult(4, "/m/4.mp3", 5_000, 100, null, 0.0, null, AnalysisInfo.STATE_FAILED)
            // 1 needs both parts, 2 is tagged but never analysed, 3 is not tag-scanned yet, 4 failed for good.
            assertEquals(listOf(1L, 2L), dao.getPendingAnalysis(10).map { it.id })
            assertEquals(2, dao.countPendingAnalysis())
            dao.writeAnalysisResult(2, "/m/2.mp3", 5_000, 100, 120.0, 0.8, 0.5, AnalysisInfo.STATE_DONE)
            assertEquals(listOf(1L), dao.getPendingAnalysis(10).map { it.id })
            // Analysed but never measured (untagged): done for the analysis, and waits for its loudness alone (D-175).
            dao.writeAnalysisResult(1, "/m/1.mp3", 5_000, 100, null, 0.1, 0.3, AnalysisInfo.STATE_DONE)
            assertEquals(emptyList(), dao.getPendingAnalysis(10).map { it.id })
            assertEquals(listOf(1L), dao.getPendingLoudness(10).map { it.id })
            assertEquals(1, dao.countPendingLoudness())
            dao.writeR128Result(1, "/m/1.mp3", 5_000, 100, -12.0, 0.8, 5, R128Info.STATE_DONE, "5000:100")
            assertEquals(0, dao.countPendingLoudness())
            assertEquals(0, dao.countPendingAnalysis())
        } finally { db.close() }
    }

    /** A mix too long for one run would otherwise be cut off and started again every night, ahead of all other songs. */
    @Test fun longFilesComeLast() = runBlocking {
        val db = newDb()
        try {
            val dao = db.songDao()
            dao.upsertAll(listOf(entity(1).copy(durationMs = 36_000_000), entity(2), entity(3)).map { it.copy(rgScanned = true) })
            assertEquals(listOf(2L, 3L, 1L), dao.getPendingAnalysis(10).map { it.id })
        } finally { db.close() }
    }

    @Test fun staleAnalysisWriteIsDroppedWhenFileChanged() = runBlocking {
        val db = newDb()
        try {
            val dao = db.songDao()
            dao.upsertAll(listOf(entity(1)))
            assertEquals(0, dao.writeAnalysisResult(1, "/m/1.mp3", 4_000, 100, 120.0, 0.8, 0.5, AnalysisInfo.STATE_DONE))
            assertEquals(0, dao.getById(1)!!.analysisState)
            assertEquals(1, dao.writeAnalysisResult(1, "/m/1.mp3", 5_000, 100, 120.0, 0.8, 0.5, AnalysisInfo.STATE_DONE))
            val row = dao.getById(1)!!
            assertEquals(120.0, row.bpm)
            assertEquals(0.8, row.bpmConfidence)
            assertEquals(0.5, row.energy)
            assertEquals(AnalysisInfo.STATE_DONE, row.analysisState)
            assertEquals(AnalysisInfo(120.0, 0.8, 0.5, AnalysisInfo.STATE_DONE), row.toModel().analysis)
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
            dao.writeAnalysisResult(1, "/m/1.mp3", 5_000, 100, 128.0, 0.9, 0.7, AnalysisInfo.STATE_DONE)
            dao.writeAnalysisResult(2, "/m/2.mp3", 5_000, 100, 90.0, 0.6, 0.4, AnalysisInfo.STATE_DONE)

            repo.sync() // nothing changed
            assertEquals(-12.0, dao.getById(1)!!.r128TrackLufs)
            assertEquals(50, dao.getById(1)!!.r128Blocks)
            assertEquals(128.0, dao.getById(1)!!.bpm)
            assertEquals(AnalysisInfo.STATE_DONE, dao.getById(2)!!.analysisState)

            next = listOf(song(1), song(2, mtime = 999)) // song 2 was rewritten
            repo.sync()
            assertEquals(1, dao.getById(1)!!.r128State)
            assertEquals(-12.0, dao.getById(1)!!.r128TrackLufs)
            val two = dao.getById(2)!!
            assertEquals(0, two.r128State)
            assertNull(two.r128TrackLufs)
            // Tempo and energy follow the same rule: kept for the untouched file, dropped for the rewritten one.
            assertEquals(128.0, dao.getById(1)!!.bpm)
            assertEquals(0.7, dao.getById(1)!!.energy)
            assertEquals(AnalysisInfo.STATE_DONE, dao.getById(1)!!.analysisState)
            assertEquals(AnalysisInfo.STATE_NEVER, two.analysisState)
            assertNull(two.bpm)
            assertNull(two.energy)
            assertEquals(0.0, two.bpmConfidence)
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin(); db.close()
        }
    }
}

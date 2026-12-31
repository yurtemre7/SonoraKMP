package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.audio.replaygain.ByteArraySource
import de.yurtemre.sonora.shared.db.DaoLoudnessStore
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.library.TagEdit
import de.yurtemre.sonora.shared.model.AnalysisInfo
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.BackgroundWork
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.EnrichmentPart
import de.yurtemre.sonora.shared.repo.api.LibraryScanner
import de.yurtemre.sonora.shared.repo.api.ScanResult
import de.yurtemre.sonora.shared.repo.api.SyncOutcome
import de.yurtemre.sonora.shared.repo.impl.LibraryPlatform
import de.yurtemre.sonora.shared.repo.impl.LibraryRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.LibrarySettings
import de.yurtemre.sonora.shared.repo.impl.MediaIndex
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** D-145: the slow part of a scan neither reloads the library all the time nor stays unfinished, and lost covers come back. */
class LargeLibraryTest {
    private val db = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
        .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
    private val dao = db.songDao()
    private val scopes = mutableListOf<CoroutineScope>()
    private var found = listOf(song(1), song(2))
    private var scans = 0
    private var folderThere = true

    /** What the cover pass delivers, and whether it gets through all albums. */
    private var covers = mapOf(1L to "/cache/1.a.jpg", 2L to "/cache/2.a.jpg")
    private var coversComplete = true
    /** Held open = the app is killed while the covers are being read. */
    private var coversHang = false
    private val lostCovers = CopyOnWriteArrayList<String>()
    private var filesReadable = true

    private val scanner = object : LibraryScanner {
        override suspend fun scan(folderPath: String?, folderUri: String?, cached: List<Song>): ScanResult? {
            scans++
            return if (folderThere) ScanResult(found, null) else null
        }
        override suspend fun enrichIncremental(
            folderPath: String?, folderUri: String?, songs: List<Song>,
            onProgress: (BackgroundWork.Stage, Int, Int) -> Unit, onPart: suspend (EnrichmentPart) -> Unit,
        ) {
            if (coversHang) awaitCancellation()
            onPart(EnrichmentPart.Artwork(covers))
            onPart(EnrichmentPart.ArtworkFinished(coversComplete))
        }
    }
    private val index = object : MediaIndex {
        override suspend fun token(folderPath: String?) = "a"
        override fun isGone(filePath: String) = false
    }
    private val settings = object : LibrarySettings {
        var synced: Long? = null
        var stored: String? = null
        var enriched = false
        override suspend fun scanFolder() = null to null
        override suspend fun lastSyncMs() = synced
        override suspend fun postponeUntilMs() = 0L
        override suspend fun colorlessPaths() = emptySet<String>()
        override suspend fun recordSync(timestampMs: Long, durationMs: Long) { synced = timestampMs }
        override suspend fun setPostponeUntil(ms: Long) {}
        override suspend fun addColorless(paths: Set<String>) {}
        override suspend fun syncedIndexToken() = stored
        override suspend fun recordIndexToken(token: String) { stored = token }
        override suspend fun enrichmentDone() = enriched
        override suspend fun setEnrichmentDone(done: Boolean) { enriched = done }
    }

    /** The app, started once more on the same data. */
    private fun startApp(): LibraryRepositoryImpl {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        return LibraryRepositoryImpl(
            db, scanner, settings,
            LibraryPlatform(
                openByteSource = { if (filesReadable) ByteArraySource(ByteArray(0)) else throw java.io.IOException("busy") },
                extractSeedColor = { 0x112233 },
                isLostCover = { it in lostCovers },
            ),
            Clock { 5_000 }, scope, seedStartDelayMs = 0, seedItemDelayMs = 0, mediaIndex = index,
        )
    }
    private suspend fun killApp() { scopes.last().coroutineContext[Job]!!.cancelAndJoin() }

    @AfterTest fun tearDown() = runBlocking { scopes.forEach { it.coroutineContext[Job]!!.cancelAndJoin() }; db.close() }

    private fun song(id: Long) = Song(id, "s$id", "x", "y", 1, "/m/$id.opus", lastModifiedMs = 100, fileSize = 5, albumId = id)
    private suspend fun await(what: suspend () -> Boolean) = withTimeout(10_000) { while (!what()) delay(10) }
    private suspend fun cover(id: Long) = dao.getById(id)!!.artworkPath

    // Reloads

    /** 4,000 songs: the list may be reloaded once every two seconds. */
    private suspend fun bigLibrary(): Pair<LibraryRepositoryImpl, CopyOnWriteArrayList<List<Song>>> {
        found = (1L..4_000L).map(::song)
        covers = emptyMap()
        val repo = startApp()
        repo.sync()
        await { settings.enriched && dao.getUnscannedGain().isEmpty() }
        val seen = CopyOnWriteArrayList<List<Song>>()
        scopes.last().launch { repo.songs.collect { seen += it } }
        await { seen.isNotEmpty() }
        delay(2_500) // whatever the scan left behind is through
        return repo to seen
    }

    @Test fun manySmallBackgroundWritesReloadALargeLibraryOnlyNowAndThen() = runBlocking {
        val (_, seen) = bigLibrary()
        val before = seen.size
        for (i in 1L..40L) { dao.updateArtworkForAlbum(i, "/c/$i.jpg"); delay(50) }
        assertTrue(seen.size - before <= 3, "${seen.size - before} reloads for 40 writes")
        await { seen.last().single { it.id == 40L }.artworkPath != null } // nothing is lost at the end
    }

    @Test fun whatTheUserChangesShowsAtOnce() = runBlocking {
        val (repo, seen) = bigLibrary()
        dao.updateArtworkForAlbum(1, "/c/1.jpg")
        await { seen.last().single { it.id == 1L }.artworkPath != null }
        dao.updateArtworkForAlbum(4, "/c/4.jpg")
        delay(300) // this one waits; the next change must not wait with it
        withTimeout(1_000) {
            repo.updateTags(2, TagEdit(title = "New", artist = "x", album = "y"))
            while (seen.last().single { it.id == 2L }.title != "New") delay(10)
        }
        found = found.drop(1)
        withTimeout(1_500) {
            repo.sync()
            while (seen.last().size != 3_999) delay(10)
        }
        dao.updateArtworkForAlbum(3, "/c/3.jpg")
        withTimeout(1_000) {
            repo.showChangesNow()
            while (seen.last().single { it.id == 3L }.artworkPath == null) delay(10)
        }
    }

    @Test fun oneAnalysedSongIsOneChange() = runBlocking {
        found = (1L..50L).map(::song)
        startApp().sync()
        val halves = CopyOnWriteArrayList<Long>()
        val seen = CopyOnWriteArrayList<Int>()
        scopes.last().launch {
            dao.observeAll().collect { rows ->
                halves += rows.filter { (it.r128TrackLufs == null) != (it.bpm == null) }.map { it.id }
                seen += rows.count { it.bpm != null }
            }
        }
        await { seen.isNotEmpty() }
        val store = DaoLoudnessStore(dao, db.songShapeDao())
        for (s in found) {
            assertTrue(store.write(s, R128Info(-9.0, 0.5, 10, R128Info.STATE_DONE, "5:100"), AnalysisInfo(120.0, 0.9, 0.5, AnalysisInfo.STATE_DONE)))
        }
        await { seen.last() == 50 }
        assertEquals(emptyList<Long>(), halves.toList())
    }

    // Closed during the first scan

    @Test fun coversCutShortByClosingTheAppGoOnAtTheNextStart() = runBlocking {
        coversHang = true
        startApp().sync()
        killApp()
        assertNull(cover(1))
        coversHang = false
        val repo = startApp()
        repo.syncIfChanged()
        await { cover(1) != null && settings.enriched }
        await { dao.getById(1)!!.seedColor != null }
        val scansSoFar = scans
        assertNull(repo.syncIfChanged()) // finished: from now on nothing is scanned again
        assertEquals(scansSoFar, scans)
    }

    @Test fun coversThatRanOutOfTimeGoOnAtTheNextStart() = runBlocking {
        coversComplete = false
        covers = mapOf(1L to "/cache/1.a.jpg")
        startApp().sync()
        await { cover(1) != null }
        killApp()
        coversComplete = true
        covers = mapOf(2L to "/cache/2.a.jpg")
        startApp().syncIfChanged()
        await { cover(2) != null }
        assertEquals("/cache/1.a.jpg", cover(1))
    }

    @Test fun aRunningPassIsLeftAlone() = runBlocking {
        coversHang = true
        val repo = startApp()
        repo.sync()
        assertNull(repo.syncIfChanged())
        assertEquals(1, scans)
    }

    @Test fun volumeLengthsAndColoursGoOnEvenWhenTheCoversWereDone() = runBlocking {
        filesReadable = false
        startApp().sync()
        await { settings.enriched && dao.getById(1)!!.seedColor != null }
        killApp()
        dao.updateSeedColor(1, null)
        assertEquals(2, dao.getUnscannedGain().size)
        filesReadable = true
        assertNull(startApp().syncIfChanged())
        await { dao.getUnscannedGain().isEmpty() && dao.getById(1)!!.seedColor != null }
        assertEquals(1, scans)
    }

    // Covers removed by Android

    @Test fun coversAndroidRemovedComeBackWhenTheAppOpens() = runBlocking {
        startApp().sync()
        await { settings.enriched }
        killApp()
        lostCovers += "/cache/1.a.jpg"
        covers = mapOf(1L to "/cache/1.b.jpg")
        assertIs<SyncOutcome.Success>(startApp().syncIfChanged())
        await { cover(1) == "/cache/1.b.jpg" }
        assertEquals("/cache/2.a.jpg", cover(2))
    }

    @Test fun aLostCoverThatCannotBeMadeAgainIsNotLookedForEveryTime() = runBlocking {
        startApp().sync()
        await { settings.enriched }
        killApp()
        val repo = startApp()
        lostCovers += "/cache/1.a.jpg"
        covers = emptyMap()
        repo.syncIfChanged()
        await { cover(1) == null && settings.enriched }
        assertNull(repo.syncIfChanged())
        assertEquals(2, scans)
    }

    @Test fun aMissingFolderLosesNoCovers() = runBlocking {
        startApp().sync()
        await { settings.enriched }
        killApp()
        val repo = startApp()
        lostCovers += "/cache/1.a.jpg"
        folderThere = false
        assertEquals(SyncOutcome.FolderMissing, repo.syncIfChanged())
        assertEquals("/cache/1.a.jpg", cover(1))
    }
}

package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.audio.replaygain.ByteArraySource
import de.yurtemre.sonora.shared.db.FavoriteSongEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.repo.api.NoMusicAccessException
import de.yurtemre.sonora.shared.db.toEntity
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.LibraryScanner
import de.yurtemre.sonora.shared.repo.api.ScanResult
import de.yurtemre.sonora.shared.repo.api.SyncOutcome
import de.yurtemre.sonora.shared.repo.impl.LibraryPlatform
import de.yurtemre.sonora.shared.repo.impl.LibraryRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.LibrarySettings
import de.yurtemre.sonora.shared.repo.impl.MediaIndex
import de.yurtemre.sonora.shared.repo.impl.StatsRepositoryImpl
import de.yurtemre.sonora.shared.stats.PlayEndReason
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

/** LIB-30: the scan at app start runs only when Android's index changed, and never empties the library by surprise. */
class QuietSyncTest {
    private val db = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
        .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var found: ScanResult? = ScanResult(listOf(song(1), song(2)), null)
    private var scans = 0
    private var failure: Exception? = null
    private val renumbered = mutableListOf<Map<Long, Long>>()
    private var syncingDuringScan = false
    private var token: String? = "a"
    /** Set: a scan waits here once it has [started]. */
    private var gate: CompletableDeferred<Unit>? = null
    private var started = CompletableDeferred<Unit>()
    private var folder: String? = null
    private val gone = mutableSetOf<String>()
    private lateinit var repo: LibraryRepositoryImpl

    private val scanner = object : LibraryScanner {
        override suspend fun scan(folderPath: String?, folderUri: String?, cached: List<Song>): ScanResult? {
            scans++
            syncingDuringScan = repo.isSyncing.first()
            val result = found
            failure?.let { throw it }
            gate?.also { started.complete(Unit) }?.await()
            return result
        }
    }
    private val index = object : MediaIndex {
        override suspend fun token(folderPath: String?) = token
        override fun isGone(filePath: String) = filePath in gone
    }
    private val settings = object : LibrarySettings {
        var synced: Long? = null
        var stored: String? = null
        override suspend fun scanFolder() = folder to null
        override suspend fun lastSyncMs() = synced
        override suspend fun postponeUntilMs() = 0L
        override suspend fun colorlessPaths() = emptySet<String>()
        override suspend fun recordSync(timestampMs: Long, durationMs: Long) { synced = timestampMs }
        override suspend fun setPostponeUntil(ms: Long) {}
        override suspend fun addColorless(paths: Set<String>) {}
        override suspend fun syncedIndexToken() = stored
        override suspend fun recordIndexToken(token: String) { stored = token }
    }

    init {
        repo = LibraryRepositoryImpl(
            db, scanner, settings, LibraryPlatform({ ByteArraySource(ByteArray(0)) }, { null }), Clock { 5_000 }, scope, mediaIndex = index,
            onRenumbered = { renumbered += it },
        )
    }

    @AfterTest fun tearDown() = runBlocking { scope.coroutineContext[Job]!!.cancelAndJoin(); db.close() }

    private fun song(id: Long) = Song(id, "s$id", "x", "y", 1, "/m/$id.mp3")
    private suspend fun ids() = db.songDao().getAll().map { it.id }.toSet()

    @Test fun nothingBeforeTheFirstScan() = runBlocking {
        assertNull(repo.syncIfChanged())
        assertEquals(0, scans)
    }

    @Test fun scansOnlyWhenTheIndexChangedSinceTheLastScan() = runBlocking {
        repo.sync()
        assertNull(repo.syncIfChanged())
        assertEquals(1, scans)
        token = "b"
        found = ScanResult(listOf(song(1), song(2), song(3)), null)
        assertIs<SyncOutcome.Success>(repo.syncIfChanged())
        assertEquals(setOf(1L, 2L, 3L), ids())
        assertNull(repo.syncIfChanged())
        assertEquals(2, scans)
    }

    @Test fun nothingWhenAndroidDoesNotAnswer() = runBlocking {
        repo.sync()
        token = null
        assertNull(repo.syncIfChanged())
        assertEquals(1, scans)
    }

    @Test fun showsNoProgress() = runBlocking {
        repo.sync()
        assertEquals(true, syncingDuringScan)
        token = "b"
        repo.syncIfChanged()
        assertFalse(syncingDuringScan)
    }

    @Test fun dropsOnlySongsWhoseFileIsGone() = runBlocking {
        repo.sync()
        token = "b"
        gone += "/m/2.mp3"
        found = ScanResult(listOf(song(3)), null) // 1: on a card that is out, 2: deleted
        repo.syncIfChanged()
        assertEquals(setOf(1L, 3L), ids())
        repo.sync() // asked for by the user: the scan has the last word
        assertEquals(setOf(3L), ids())
    }

    @Test fun aFailedScanIsTriedAgainNextTime() = runBlocking {
        repo.sync()
        token = "b"
        found = null
        assertEquals(SyncOutcome.FolderMissing, repo.syncIfChanged())
        found = ScanResult(listOf(song(1)), null)
        assertIs<SyncOutcome.Success>(repo.syncIfChanged())
        Unit
    }

    /** Android rebuilt its index: the scan nobody asked for sees the same files under ids that overlap the old ones. */
    @Test fun renumberedSongsKeepTheirPlaysAndDiary() = runBlocking {
        repo.sync()
        val stats = StatsRepositoryImpl(db)
        repeat(3) { stats.recordCompleteListen(1, 10, 0, "2026-01-01", null, 9) }
        stats.recordCompleteListen(2, 20, 0, "2026-01-01", null, 9)
        stats.recordPlayEvent(1, 100, 101, 1, 1, PlayEndReason.Completed)
        stats.recordPlayEvent(2, 200, 201, 1, 1, PlayEndReason.Completed)
        token = "b"
        found = ScanResult(listOf(song(1).copy(id = 2), song(2).copy(id = 3), song(3).copy(id = 1)), null)
        assertEquals(mapOf(1L to 2L, 2L to 3L), assertIs<SyncOutcome.Success>(repo.syncIfChanged()).idRemap)
        assertEquals(mapOf(2L to 3, 3L to 1), db.statsDao().getAllSongStats().associate { it.songId to it.plays })
        assertEquals(mapOf(2L to 100L, 3L to 200L), db.playEventDao().getAll().associate { it.songId to it.startedAtMs })
        assertEquals(2, db.statsDao().getSummary()?.firstPlayedSongId)
        assertEquals(2, renumbered.last()[1])
        assertEquals(3, renumbered.last()[2])
    }

    @Test fun aSongOnACardThatIsOutKeepsItsPlaysWhenItsIdIsGivenAway() = runBlocking {
        repo.sync()
        StatsRepositoryImpl(db).recordCompleteListen(1, 10, 0, "2026-01-01", null, 9)
        StatsRepositoryImpl(db).recordPlayEvent(1, 100, 101, 1, 1, PlayEndReason.Completed)
        found = ScanResult(listOf(song(2), song(3).copy(id = 1)), null) // asked for: song 1 leaves the library
        val away = assertIs<SyncOutcome.Success>(repo.sync()).idRemap.getValue(1)
        assertEquals(listOf(away), db.statsDao().getAllSongStats().map { it.songId })
        found = ScanResult(listOf(song(2), song(3).copy(id = 1), song(1).copy(id = 8)), null)
        repo.sync()
        assertEquals(listOf(8L), db.statsDao().getAllSongStats().map { it.songId })
        assertEquals(listOf(8L), db.playEventDao().getAll().map { it.songId })
        assertEquals(8, renumbered.last()[away]) // a queue that held it plays it again
    }

    /** The page that asked for it may be left while the scan runs. */
    @Test fun aSyncGoesOnWhenItsPageIsClosed() = runBlocking<Unit> {
        val go = CompletableDeferred<Unit>().also { gate = it }
        val page = launch(Dispatchers.IO) { repo.sync() }
        started.await()
        page.cancelAndJoin()
        go.complete(Unit)
        withTimeoutOrNull(5_000) { repo.songs.first { it.size == 2 } }
        assertEquals(setOf(1L, 2L), ids())
        withTimeout(5_000) { repo.isSyncing.first { !it } }
    }

    /** Pressing the button does something at once, also while the scan of the start still runs. */
    @Test fun aSyncShowsWhileItWaitsForTheQuietOne() = runBlocking {
        repo.sync()
        token = "b"
        val go = CompletableDeferred<Unit>().also { gate = it }
        val quiet = launch(Dispatchers.IO) { repo.syncIfChanged() }
        started.await()
        val asked = launch(Dispatchers.IO) { repo.sync() }
        val shown = withTimeoutOrNull(2_000) { repo.isSyncing.first { it } }
        go.complete(Unit)
        quiet.join(); asked.join()
        assertEquals(true, shown)
        assertFalse(repo.isSyncing.first())
    }

    /** Android's storage ignores letter case, so the old spelling still "exists". */
    @Test fun aFileRenamedInLetterCaseIsNotThereTwiceAndKeepsItsData() = runBlocking {
        repo.sync()
        db.statsDao().recordPlay(1, "/m/1.mp3", 1, 1, null)
        token = "b"
        found = ScanResult(listOf(song(1).copy(filePath = "/M/1.MP3"), song(2)), null)
        repo.syncIfChanged()
        assertEquals(setOf("/M/1.MP3", "/m/2.mp3"), db.songDao().getAll().map { it.filePath }.toSet())
        assertEquals(listOf(1L to "/M/1.MP3"), db.statsDao().getAllSongStats().map { it.songId to it.filePath })
        found = ScanResult(listOf(song(9).copy(filePath = "/M/1.mp3"), song(2)), null) // and with another id
        repo.sync()
        assertEquals(listOf(9L to "/M/1.mp3"), db.statsDao().getAllSongStats().map { it.songId to it.filePath })
    }

    @Test fun songsOutsideTheMusicFolderDoNotComeBackQuietly() = runBlocking {
        repo.sync()
        folder = "/other"
        token = "b"
        found = ScanResult(listOf(song(3).copy(filePath = "/other/3.mp3")), null)
        repo.syncIfChanged()
        assertEquals(setOf(3L), ids())
    }

    /** A new cover is no new song: what was worked out about its sound stays. */
    @Test fun anotherCoverKeepsWhatIsKnownAboutTheSong() = runBlocking {
        val known = song(1).copy(genre = "Rock", bitrate = 128, tagsRead = true, artworkPath = "/art/old.jpg", seedColor = 7, trackNumber = 3)
        db.songDao().upsertAll(listOf(known.toEntity().copy(r128TrackLufs = -9.5, r128State = 2, bpm = 120.0)))
        found = ScanResult(listOf(song(1).copy(artworkPath = "/art/new.jpg")), null)
        repo.sync()
        val now = db.songDao().getAll().single()
        assertEquals("/art/new.jpg", now.artworkPath)
        assertNull(now.seedColor)
        assertEquals(listOf<Any?>("Rock", 128, true, 3, -9.5, 120.0), listOf(now.genre, now.bitrate, now.tagsRead, now.trackNumber, now.r128TrackLufs, now.bpm))
    }

    /** Earlier versions could keep a file under both spellings. The song stays, once, with the data of both. */
    @Test fun aFileKeptUnderTwoSpellingsBecomesOneSong() = runBlocking {
        for ((older, newer) in listOf(9L to 1L, 1L to 9L)) {
            db.songDao().clearAll()
            // The song as this very scan writes it: nothing about it is new, which is when it was lost.
            found = ScanResult(listOf(song(newer).copy(filePath = "/m/x.mp3")), null)
            repo.sync()
            val row = db.songDao().getAll().single()
            db.songDao().upsertAll(listOf(row.copy(id = older, filePath = "/m/X.mp3")))
            db.statsDao().recordPlay(older, "/m/X.mp3", 1, 1, null)
            db.favoritesDao().upsertSongs(listOf(FavoriteSongEntity(older, "/m/X.mp3", 1)))
            repo.sync()
            assertEquals(listOf(newer to "/m/x.mp3"), db.songDao().getAll().map { it.id to it.filePath })
            assertEquals(listOf(newer), db.statsDao().getAllSongStats().map { it.songId })
            assertEquals(listOf(newer), db.favoritesDao().getSongs().map { it.songId })
            db.statsDao().getAllSongStats().forEach { db.relinkDao().deleteStats(it.songId) }
            db.relinkDao().deleteFavorite(newer)
        }
    }

    @Test fun syncsThatWaitAreOne() = runBlocking {
        val go = CompletableDeferred<Unit>().also { gate = it }
        val first = launch(Dispatchers.IO) { repo.sync() }
        started.await()
        val more = List(5) { launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { repo.sync() } }
        go.complete(Unit)
        (more + first).forEach { it.join() }
        assertEquals(2, scans, "the running one, and one for whatever changed since")
        assertFalse(repo.isSyncing.first())
    }

    @Test fun aSyncTakesWhatTheFileSaysAndKeepsWhatOnlyTheLibraryKnows() = runBlocking {
        val old = song(1).copy(artist = "", durationMs = 0, genre = "Rock", dateAddedMs = 100, lastModifiedMs = 5_000, fileSize = 1)
        db.songDao().upsertAll(listOf(old.toEntity()))
        // Android could not read the file at first; its index was rebuilt since.
        found = ScanResult(listOf(old.copy(title = "Named", artist = "Now", durationMs = 9_000, genre = null, dateAddedMs = 900)), null)
        repo.sync()
        db.songDao().getAll().single().let {
            assertEquals(listOf<Any?>("Named", "Now", 9_000L, "Rock", 100L), listOf(it.title, it.artist, it.durationMs, it.genre, it.dateAddedMs))
        }
        // Another app took the genre out, and the file itself was read.
        found = ScanResult(listOf(old.copy(artist = "Now", genre = null, tagsRead = true, lastModifiedMs = 9_000, dateAddedMs = 900)), null)
        repo.sync()
        assertEquals(null to 100L, db.songDao().getAll().single().let { it.genre to it.dateAddedMs })
    }

    @Test fun aSongInAndroidsTrashLeavesQuietlyToo() = runBlocking {
        found = ScanResult(listOf(song(1), song(2).copy(filePath = "/m/.trashed-1790000000-2.mp3")), null)
        repo.sync()
        token = "b"
        found = ScanResult(listOf(song(1)), null)
        repo.syncIfChanged()
        assertEquals(setOf(1L), ids())
    }

    @Test fun everyReasonForNoResultIsToldApartAndTheLibraryStays() = runBlocking {
        repo.sync()
        found = null
        assertEquals(SyncOutcome.FolderMissing, repo.sync())
        failure = NoMusicAccessException()
        assertEquals(SyncOutcome.NoAccess, repo.sync())
        failure = IllegalStateException("x")
        assertIs<SyncOutcome.Failed>(repo.sync())
        assertEquals(setOf(1L, 2L), ids())
    }

    @Test fun aFolderImageThatIsGoneLeavesTheSongsToo() = runBlocking {
        fun with(art: String?) = ScanResult(listOf(song(1).copy(artworkPath = art, lastModifiedMs = 1, fileSize = 1)), null)
        found = with("/m/cover.jpg")
        repo.sync()
        db.songDao().updateSeedColor(1, 7)
        found = with(null) // the file itself is the same
        repo.sync()
        assertEquals(null to null, db.songDao().getAll().single().let { it.artworkPath to it.seedColor })
        found = with("/m/cover.jpg")
        repo.sync()
        found = with(null).copy(complete = false) // perhaps only the images could not be listed
        repo.sync()
        assertEquals("/m/cover.jpg", db.songDao().getAll().single().artworkPath)
        found = with("/data/cache/album_art/art_album_5.x.jpg")
        repo.sync()
        found = with(null) // a cover of the cache is only not looked up yet
        repo.sync()
        assertEquals("/data/cache/album_art/art_album_5.x.jpg", db.songDao().getAll().single().artworkPath)
    }

    @Test fun theColorGoesWithTheCover() = runBlocking {
        val dao = db.songDao()
        dao.upsertAll(listOf(song(1).copy(albumId = 5, artworkPath = "a", seedColor = 7).toEntity()))
        dao.updateArtworkForAlbum(5, "a")
        assertEquals(7, dao.getAll().single().seedColor)
        dao.updateArtworkForAlbum(5, "b")
        assertNull(dao.getAll().single().seedColor)
        dao.updateSeedColor(1, 8)
        dao.clearArtwork(listOf("b"))
        assertEquals(null to null, dao.getAll().single().let { it.artworkPath to it.seedColor })
    }
}

package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.audio.replaygain.ByteArraySource
import de.yurtemre.sonora.shared.db.SonoraDatabase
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
    private val renumbered = mutableListOf<Map<Long, Long>>()
    private var syncingDuringScan = false
    private var token: String? = "a"
    private val gone = mutableSetOf<String>()
    private lateinit var repo: LibraryRepositoryImpl

    private val scanner = object : LibraryScanner {
        override suspend fun scan(folderPath: String?, folderUri: String?, cached: List<Song>): ScanResult? {
            scans++
            syncingDuringScan = repo.isSyncing.first()
            return found
        }
    }
    private val index = object : MediaIndex {
        override suspend fun token(folderPath: String?) = token
        override fun isGone(filePath: String) = filePath in gone
    }
    private val settings = object : LibrarySettings {
        var synced: Long? = null
        var stored: String? = null
        override suspend fun scanFolder() = null to null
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
}

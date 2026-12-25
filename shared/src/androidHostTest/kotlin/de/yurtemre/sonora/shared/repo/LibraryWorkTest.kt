package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.audio.replaygain.ByteArraySource
import de.yurtemre.sonora.shared.db.CueTrackEntity
import de.yurtemre.sonora.shared.db.FavoriteSongEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.db.toEntity
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.LibraryScanner
import de.yurtemre.sonora.shared.repo.api.ScanResult
import de.yurtemre.sonora.shared.repo.api.SyncOutcome
import de.yurtemre.sonora.shared.repo.impl.LibraryPlatform
import de.yurtemre.sonora.shared.repo.impl.LibraryRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.LibrarySettings
import de.yurtemre.sonora.shared.repo.impl.MediaIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** What a change of the library costs: which songs become new objects, and which thread compares the lists. */
class LibraryWorkTest {
    private val db = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
        .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val caller = Executors.newSingleThreadExecutor { Thread(it, "caller") }.asCoroutineDispatcher()

    @AfterTest fun tearDown() = runBlocking {
        scope.coroutineContext[Job]!!.cancelAndJoin()
        db.close()
        caller.close()
    }

    /** Threads that walked through what the scan found or asked whether a file is gone. */
    private val workers: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private inner class WatchedList(private val songs: List<Song>) : AbstractList<Song>() {
        override val size get() = songs.size
        override fun get(index: Int): Song { workers += threadName(); return songs[index] }
    }

    /** Without the coroutine name that debug mode adds. */
    private fun threadName() = Thread.currentThread().name.substringBefore(" @")

    private var found = listOf<Song>()
    private val settings = object : LibrarySettings {
        var synced: Long? = null
        override suspend fun scanFolder() = null to null
        override suspend fun lastSyncMs() = synced
        override suspend fun postponeUntilMs() = 0L
        override suspend fun colorlessPaths() = emptySet<String>()
        override suspend fun recordSync(timestampMs: Long, durationMs: Long) { synced = timestampMs }
        override suspend fun setPostponeUntil(ms: Long) {}
        override suspend fun addColorless(paths: Set<String>) {}
        override fun cueTracksVisible() = flowOf(true)
    }
    private val repo = LibraryRepositoryImpl(
        db,
        object : LibraryScanner {
            override suspend fun scan(folderPath: String?, folderUri: String?, cached: List<Song>) = ScanResult(WatchedList(found), null)
        },
        settings, LibraryPlatform({ ByteArraySource(ByteArray(0)) }, { null }), Clock { 5_000 }, scope,
        mediaIndex = object : MediaIndex {
            override suspend fun token(folderPath: String?) = "t"
            override fun isGone(filePath: String): Boolean { workers += threadName(); return false }
        },
    )

    private fun song(id: Long) = Song(id, "s$id", "x", "y", 60_000, "/m/$id.opus", lastModifiedMs = 100, fileSize = 5, albumId = 1)
    /** Somebody always looks at the songs, as in the app; the list would otherwise start over after a while. */
    private fun watch() = scope.launch { repo.songs.collect {} }
    private suspend fun awaitSongs(what: (List<Song>) -> Boolean) = withTimeout(10_000) { repo.songs.first(what) }

    @Test fun aFavouriteMakesOnlyItsOwnSongNew() = runBlocking {
        db.songDao().upsertAll((1L..20L).map { song(it).copy(r128 = R128Info(-10.0, 0.5, 10, R128Info.STATE_DONE)).toEntity() })
        db.favoritesDao().upsertSongs(listOf(FavoriteSongEntity(3, "/m/3.opus", 1)))
        watch()
        val before = awaitSongs { it.size == 20 && it[2].isFavorite }
        db.favoritesDao().upsertSongs(listOf(FavoriteSongEntity(7, "/m/7.opus", 2)))
        val after = awaitSongs { l -> l.count { it.isFavorite } == 2 }
        assertEquals(listOf(7L), after.filterIndexed { i, s -> s !== before[i] }.map { it.id })
        assertEquals(2L, after[6].favoriteDateMs)
        db.favoritesDao().deleteSongs(listOf(3))
        val last = awaitSongs { l -> l.count { it.isFavorite } == 1 }
        assertEquals(listOf(3L), last.filterIndexed { i, s -> s !== after[i] }.map { it.id })
        assertEquals(null, last[2].favoriteDateMs)
    }

    @Test fun aReloadKeepsTheSongsThatDidNotChange() = runBlocking {
        db.songDao().upsertAll((1L..20L).map { song(it).toEntity() })
        watch()
        val before = awaitSongs { it.size == 20 }
        db.songDao().updateSeedColor(5, 0x112233)
        repo.showChangesNow()
        val recoloured = awaitSongs { it[4].seedColor != null }
        assertEquals(listOf(5L), recoloured.filterIndexed { i, s -> s !== before[i] }.map { it.id })
        // Everything moves up one place: the songs are found again by their id.
        db.songDao().deleteByIds(listOf(1))
        repo.showChangesNow()
        val shorter = awaitSongs { it.size == 19 }
        shorter.forEachIndexed { i, s -> assertSame(recoloured[i + 1], s) }
    }

    @Test fun cueTracksKeepTheirOwnFavourite() = runBlocking {
        db.songDao().upsertAll(listOf(song(1), song(2)).map { it.toEntity() })
        fun track(no: Int) = CueTrackEntity(
            virtualId = -no.toLong(), filePath = "/m/1.opus", cuePath = "/m/1.cue", trackNo = no, title = "t$no",
            artist = null, album = null, albumArtist = null, genre = null, year = null,
            startMs = (no - 1) * 30_000L, endMs = no * 30_000L, source = "cue",
        )
        db.cueTrackDao().replaceAll(listOf(track(1), track(2)))
        // The file itself is a favourite too, which says nothing about its tracks.
        db.favoritesDao().upsertSongs(listOf(FavoriteSongEntity(1, "/m/1.opus", 1), FavoriteSongEntity(-2, "/m/1.opus", 5)))
        watch()
        val songs = awaitSongs { it.size == 3 && it.any(Song::isFavorite) }
        assertEquals(listOf(-1L to null, -2L to 5L, 2L to null), songs.map { it.id to it.favoriteDateMs })
        db.favoritesDao().upsertSongs(listOf(FavoriteSongEntity(2, "/m/2.opus", 9)))
        val after = awaitSongs { it[2].isFavorite }
        assertSame(songs[0], after[0])
        assertSame(songs[1], after[1])
        assertNotSame(songs[2], after[2])
    }

    @Test fun theScanIsComparedOffTheCallersThread() = runBlocking {
        found = (1L..20L).map(::song)
        withContext(caller) {
            assertIs<SyncOutcome.Success>(repo.sync())
            assertEquals("caller", threadName())
        }
        assertTrue(workers.isNotEmpty() && "caller" !in workers, "sync: $workers")
        workers.clear()
        settings.synced = 1
        found = found.drop(1)
        val quiet = withContext(caller) { repo.syncIfChanged() }
        assertEquals(20, assertIs<SyncOutcome.Success>(quiet).songCount)
        assertTrue(workers.isNotEmpty() && "caller" !in workers, "syncIfChanged: $workers")
    }
}

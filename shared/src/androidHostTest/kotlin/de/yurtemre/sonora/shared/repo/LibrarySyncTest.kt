package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.audio.replaygain.ByteArraySource
import de.yurtemre.sonora.shared.db.FavoriteSongEntity
import de.yurtemre.sonora.shared.db.PlaylistEntity
import de.yurtemre.sonora.shared.db.PlaylistEntryEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.LibraryScanner
import de.yurtemre.sonora.shared.repo.api.ScanEnrichment
import de.yurtemre.sonora.shared.repo.api.ScanResult
import de.yurtemre.sonora.shared.repo.api.SyncOutcome
import de.yurtemre.sonora.shared.repo.impl.LibraryPlatform
import de.yurtemre.sonora.shared.repo.impl.LibraryRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.LibrarySettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class LibrarySyncTest {
    @Test fun idChangeRelinksAndNullScanKeepsCache() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
            .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        var next: ScanResult? = ScanResult(listOf(Song(1, "a", "x", "y", 1, "/m/a.mp3"), Song(2, "b", "x", "y", 1, "/m/b.mp3")), emptyMap())
        val scanner = object : LibraryScanner {
            override suspend fun scan(folderPath: String?, folderUri: String?, cached: List<Song>) = next
        }
        val settings = object : LibrarySettings {
            var synced: Long? = null
            override suspend fun scanFolder() = null to null
            override suspend fun lastSyncMs() = synced
            override suspend fun postponeUntilMs() = 0L
            override suspend fun colorlessPaths() = emptySet<String>()
            override suspend fun recordSync(timestampMs: Long, durationMs: Long) { synced = timestampMs }
            override suspend fun setPostponeUntil(ms: Long) {}
            override suspend fun addColorless(paths: Set<String>) {}
        }
        val repo = LibraryRepositoryImpl(db, scanner, settings,
            LibraryPlatform({ ByteArraySource(ByteArray(0)) }, { null }), Clock { 5_000 }, scope)
        // songs is a replay=1 SharedFlow fed asynchronously from Room: first() can return the
        // pre-sync list, so await the expected state instead of sampling whatever replay holds.
        suspend fun awaitSongs(pred: (List<Song>) -> Boolean) = withTimeout(10_000) { repo.songs.first(pred) }
        try {
            assertIs<SyncOutcome.Success>(repo.sync())
            db.favoritesDao().upsertSongs(listOf(FavoriteSongEntity(1, "/m/a.mp3", 1)))
            db.playlistDao().upsertWithEntries(PlaylistEntity("p", "P", createdAtMs = 0, position = 0),
                listOf(PlaylistEntryEntity("p", 0, 2, "/m/b.mp3"), PlaylistEntryEntity("p", 1, 1, "/m/a.mp3")))
            db.statsDao().recordPlay(2, "/m/b.mp3", 1, 1, null)

            next = ScanResult(listOf(Song(11, "a", "x", "y", 1, "/m/a.mp3"), Song(12, "b", "x", "y", 1, "/m/b.mp3")), emptyMap())
            val out = assertIs<SyncOutcome.Success>(repo.sync())
            assertEquals(mapOf(1L to 11L, 2L to 12L), out.idRemap)
            assertEquals(listOf(11L), db.favoritesDao().getSongs().map { it.songId })
            assertEquals(listOf(12L, 11L), db.playlistDao().getEntries("p").map { it.songId })
            assertEquals(listOf(12L), db.statsDao().getAllSongStats().map { it.songId })
            assertEquals(true, awaitSongs { l -> l.any { it.id == 11L && it.isFavorite } }.single { it.id == 11L }.isFavorite)

            next = null
            assertEquals(SyncOutcome.FolderMissing, repo.sync())
            assertEquals(setOf(11L, 12L), awaitSongs { l -> l.map { it.id }.toSet() == setOf(11L, 12L) }.map { it.id }.toSet())

            // A partial scan (part of the tree unlistable) adds what it saw and keeps the unseen cached
            // songs instead of deleting them as stale.
            next = ScanResult(listOf(Song(21, "c", "x", "y", 1, "/m/c.mp3")), emptyMap(), complete = false)
            assertIs<SyncOutcome.Success>(repo.sync())
            assertEquals(setOf(11L, 12L, 21L), awaitSongs { l -> l.map { it.id }.toSet() == setOf(11L, 12L, 21L) }.map { it.id }.toSet())

            // A scanned song reusing a retained song's id renumbers the retained one, keeping both.
            next = ScanResult(listOf(Song(11, "d", "x", "y", 1, "/m/d.mp3")), emptyMap(), complete = false)
            assertIs<SyncOutcome.Success>(repo.sync())
            val four = awaitSongs { l -> l.size == 4 }
            assertEquals(setOf("/m/a.mp3", "/m/b.mp3", "/m/c.mp3", "/m/d.mp3"), four.map { it.filePath }.toSet())
            assertEquals(4, four.map { it.id }.toSet().size)

            // A complete scan is authoritative again: a genuinely empty folder clears the library.
            next = ScanResult(emptyList(), emptyMap())
            assertIs<SyncOutcome.Success>(repo.sync())
            assertEquals(emptyList(), awaitSongs { it.isEmpty() })
        } finally {
            // Await the repository's background jobs before closing the DB: a job still touching a closed database
            // throws in a handler-less scope, and runTest then reports it as UncaughtExceptionsBeforeTest in a later test.
            scope.coroutineContext[Job]!!.cancelAndJoin(); db.close()
        }
    }

}

internal object LibraryHostContext : android.content.ContextWrapper(null) {
    override fun getApplicationContext(): android.content.Context = this
    override fun getSystemService(name: String): Any? = null
}

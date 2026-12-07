package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.audio.replaygain.ByteArraySource
import de.yurtemre.sonora.shared.db.FavoriteSongEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.library.cue.CueSheetSource
import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.shared.library.cue.FoundCue
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.LibraryScanner
import de.yurtemre.sonora.shared.repo.api.ScanResult
import de.yurtemre.sonora.shared.repo.api.SyncOutcome
import de.yurtemre.sonora.shared.repo.impl.LibraryPlatform
import de.yurtemre.sonora.shared.repo.impl.LibraryRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.LibrarySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CueTracksLibraryTest {
    private val dir = "/storage/emulated/0/Music/Album"
    private val sheet = "FILE \"album.wav\" WAVE\n TRACK 01 AUDIO\n  TITLE \"One\"\n  INDEX 01 00:00:00\n" +
        " TRACK 02 AUDIO\n  TITLE \"Two\"\n  INDEX 01 01:00:00"

    private class Fixture(val scanFolderUri: String?) {
        val scanOn = MutableStateFlow(true)
        val singleFile = MutableStateFlow(false)
        var reads = 0
        var cues = emptyList<FoundCue>()
        val source = CueSheetSource { reads++; cues }
        val settings = object : LibrarySettings {
            override suspend fun scanFolder() = null to scanFolderUri
            override suspend fun lastSyncMs(): Long? = null
            override suspend fun postponeUntilMs() = 0L
            override suspend fun colorlessPaths() = emptySet<String>()
            override suspend fun recordSync(timestampMs: Long, durationMs: Long) {}
            override suspend fun setPostponeUntil(ms: Long) {}
            override suspend fun addColorless(paths: Set<String>) {}
            override suspend fun cueScanEnabled() = scanOn.value
            override fun cueTracksVisible() = kotlinx.coroutines.flow.combine(scanOn, singleFile) { s, f -> s && !f }
        }
    }

    private fun run(fx: Fixture, body: suspend (LibraryRepositoryImpl, SonoraDatabase) -> Unit) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
            .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val songs = listOf(
            Song(1, "Album", "Artist", "Album", 120_000, "$dir/album.flac"),
            Song(2, "Plain", "Artist", "Other", 60_000, "$dir/plain.mp3"),
        )
        val scanner = object : LibraryScanner {
            override suspend fun scan(folderPath: String?, folderUri: String?, cached: List<Song>) = ScanResult(songs, emptyMap())
        }
        val repo = LibraryRepositoryImpl(
            db, scanner, fx.settings, LibraryPlatform({ ByteArraySource(ByteArray(0)) }, { null }), Clock { 5_000 }, scope,
            cueSource = fx.source,
        )
        try { body(repo, db) } finally { scope.coroutineContext[Job]!!.cancelAndJoin(); db.close() }
    }

    @Test fun syncStoresTracksAndTheLibraryShowsThemInPlaceOfTheFile() {
        val fx = Fixture("content://tree").also { it.cues = listOf(FoundCue("$dir/album.cue", sheet)) }
        run(fx) { repo, db ->
            assertIs<SyncOutcome.Success>(repo.sync())
            assertEquals(2, db.cueTrackDao().getAll().size)
            val shown = repo.songs.first()
            assertEquals(listOf("One", "Two", "Plain"), shown.map { it.title })
            val (one, two) = shown
            assertTrue(one.id < 0 && two.id < 0)
            assertEquals(0L to 60_000L, (one.clipStartMs ?: 0L) to one.clipEndMs)
            assertEquals(60_000L to 120_000L, two.clipStartMs!! to two.clipEndMs!!)
            // getSong resolves a virtual id; the parent file is still in the table.
            assertEquals("Two", repo.getSong(two.id)!!.title)
            assertNotNull(repo.getSong(1))
            assertEquals(2, db.songDao().getAll().size)
        }
    }

    @Test fun showAsSingleFileBringsTheFileBackWithoutARescan() {
        val fx = Fixture("content://tree").also { it.cues = listOf(FoundCue("$dir/album.cue", sheet)) }
        run(fx) { repo, _ ->
            repo.sync()
            fx.singleFile.value = true
            assertEquals(listOf(1L, 2L), repo.songs.first { s -> s.none { it.id < 0 } }.map { it.id }.sorted())
            fx.singleFile.value = false
            assertEquals(2, repo.songs.first { s -> s.any { it.id < 0 } }.count { it.id < 0 })
        }
    }

    @Test fun offByDefaultReadsNothingAndShowsTheFile() {
        val fx = Fixture("content://tree").also { it.cues = listOf(FoundCue("$dir/album.cue", sheet)); it.scanOn.value = false }
        run(fx) { repo, db ->
            repo.sync()
            assertEquals(0, fx.reads)
            assertTrue(db.cueTrackDao().getAll().isEmpty())
            assertEquals(setOf(1L, 2L), repo.songs.first().map { it.id }.toSet())
        }
    }

    @Test fun onlyAPickedSafTreeIsScanned() {
        val fx = Fixture(null).also { it.cues = listOf(FoundCue("$dir/album.cue", sheet)) }
        run(fx) { repo, db ->
            repo.sync()
            assertEquals(0, fx.reads)
            assertTrue(db.cueTrackDao().getAll().isEmpty())
        }
    }

    @Test fun aRemovedSheetBringsTheFileBackOnTheNextSync() {
        val fx = Fixture("content://tree").also { it.cues = listOf(FoundCue("$dir/album.cue", sheet)) }
        run(fx) { repo, db ->
            repo.sync()
            fx.cues = emptyList()
            repo.sync()
            assertTrue(db.cueTrackDao().getAll().isEmpty())
            assertEquals(setOf(1L, 2L), repo.songs.first().map { it.id }.toSet())
        }
    }

    @Test fun virtualTracksKeepTheirOwnFavoritesAndSurviveTheRelink() {
        repeat(5) { virtualFavoriteScenario() } // small stress loop: the old snapshot read failed ~1 in 20 on CI, the waits are now explicit
    }

    private fun virtualFavoriteScenario() {
        val fx = Fixture("content://tree").also { it.cues = listOf(FoundCue("$dir/album.cue", sheet)) }
        run(fx) { repo, db ->
            repo.sync()
            // `songs` is a hot shared flow (replay = 1): right after a DB write it still replays the previous
            // snapshot, so wait for the state the test needs instead of reading whatever is cached.
            val two = withTimeout(10_000) { repo.songs.first { s -> s.any { it.title == "Two" } } }.first { it.title == "Two" }
            db.favoritesDao().upsertSongs(listOf(FavoriteSongEntity(two.id, two.filePath, 1)))
            db.relinkDao().relinkAll() // a sync of a changed library runs this: it must not fold the virtual favorite onto the parent file
            val shown = withTimeout(10_000) { repo.songs.first { s -> s.any { it.isFavorite } } }
            assertEquals(listOf("Two"), shown.filter { it.isFavorite }.map { it.title })
            assertEquals(two.id, db.favoritesDao().getSongs().single().songId)
            assertNull(repo.getSong(CueVirtualSongs.virtualId("$dir/missing.flac", 1)))
        }
    }
}

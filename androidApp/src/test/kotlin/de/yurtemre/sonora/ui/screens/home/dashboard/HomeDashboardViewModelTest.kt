package de.yurtemre.sonora.ui.screens.home.dashboard

import de.yurtemre.sonora.shared.library.DustOff
import de.yurtemre.sonora.shared.library.TimeOfDayMix
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.FavoritesRepository
import de.yurtemre.sonora.shared.repo.api.PlayEventRecord
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import de.yurtemre.sonora.shared.repo.api.SongStats
import de.yurtemre.sonora.shared.stats.PlayEndReason
import de.yurtemre.sonora.shared.stats.PlayTrace
import de.yurtemre.sonora.testing.FakeLibrary
import de.yurtemre.sonora.ui.navigation.LibraryTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * State mapping of the Home dashboard sections (Dust off, Jump back in, time-of-day mix, favourites, playlists)
 * with fake repositories and a fixed clock. The view model computes on [Dispatchers.Default], so results are
 * awaited with a timeout instead of advancing virtual time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeDashboardViewModelTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_800_000_000_000L

    private class FakeStats(initial: StatsSnapshot) : StatsRepository {
        val state = MutableStateFlow(initial)
        override val snapshot: Flow<StatsSnapshot> = state
        override suspend fun recordRecent(songId: Long, atMs: Long) {}
        override suspend fun recordCompleteListen(songId: Long, atMs: Long, weekday: Int, localDate: String, playlistId: String?, hour: Int) {}
        override suspend fun recordSkip(songId: Long) {}
        override suspend fun recordRestart(songId: Long) {}
        override suspend fun recordShuffleSession() {}
        override suspend fun recordPlayEvent(songId: Long, startedAtMs: Long, endedAtMs: Long, playedMs: Long, endPositionMs: Long, reason: PlayEndReason) {}
        override suspend fun prunePlayEvents(cutoffMs: Long): Int = 0
        override fun observePlayEventStarts(limit: Int): Flow<List<Long>> = flowOf(emptyList())
        override suspend fun playEventsBetween(fromMs: Long, toMs: Long, limit: Int): List<PlayEventRecord> = emptyList()
        override fun observePlayTraces(): Flow<List<PlayTrace>> = flowOf(emptyList())
        override suspend fun earliestPlayEventMs(): Long? = null
        override suspend fun playEventsAfter(afterId: Long, limit: Int): List<PlayEventRecord> = emptyList()
        override suspend fun deletePlayEventsBetween(fromMs: Long, toMs: Long): Int = 0
        override fun pauseRecording() {}
        override fun resumeRecording() {}
        override suspend fun reset() {}
        override suspend fun replaceAll(snapshot: StatsSnapshot) {}
        override suspend fun mergeDelta(delta: StatsSnapshot) {}
        override suspend fun relinkSongIds(idRemap: Map<Long, Long>) {}
    }

    private class FakePlaylists(initial: List<Playlist> = emptyList()) : PlaylistRepository {
        val state = MutableStateFlow(initial)
        override val playlists: Flow<List<Playlist>> = state
        override fun playlist(id: String): Flow<Playlist?> = flowOf(state.value.firstOrNull { it.id == id })
        override suspend fun create(name: String, songIds: List<Long>, description: String?): Playlist = error("unused")
        override suspend fun delete(id: String) {}
        override suspend fun rename(id: String, name: String) {}
        override suspend fun setDescription(id: String, description: String?) {}
        override suspend fun setCover(id: String, jpegBytes: ByteArray?) {}
        override suspend fun addSongs(id: String, songIds: List<Long>) {}
        override suspend fun removeSongs(id: String, songIds: List<Long>) {}
        override suspend fun reorder(id: String, songIds: List<Long>) {}
        override suspend fun createFromQueue(name: String, songIds: List<Long>): Playlist = error("unused")
        override suspend fun exportM3u(id: String, relativeTo: String?): String = ""
        override suspend fun importM3u(uri: String, fileName: String, description: String): Playlist? = null
        override suspend fun relinkSongIds(idRemap: Map<Long, Long>) {}
        override suspend fun upsertAll(playlists: List<Playlist>) {}
        override suspend fun clearAll() {}
    }

    private class FakeFavorites(initial: Map<Long, Long> = emptyMap()) : FavoritesRepository {
        override val favoriteSongs = MutableStateFlow(initial)
        override val favoriteAlbums: Flow<Map<String, Long>> = flowOf(emptyMap())
        override val favoriteArtists: Flow<Map<String, Long>> = flowOf(emptyMap())
        override suspend fun toggleSong(songId: Long, filePath: String) {}
        override suspend fun setSongsFavorite(songs: Map<Long, String>, favorite: Boolean) {}
        override suspend fun toggleAlbum(key: String) {}
        override suspend fun toggleArtist(key: String) {}
        override suspend fun mergeAll(songs: Map<Long, Pair<String, Long>>, albums: Map<String, Long>, artists: Map<String, Long>) {}
        override suspend fun relinkByPath(currentIdsByPath: Map<String, Long>) {}
        override suspend fun clearAll() {}
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun song(id: Long, title: String = "T$id", album: String = "Album $id", artist: String = "Artist") =
        Song(id = id, title = title, artist = artist, album = album, durationMs = 180_000, filePath = "/m/$id.mp3")

    private fun vm(
        songs: List<Song>,
        stats: StatsSnapshot = StatsSnapshot(),
        favorites: Map<Long, Long> = emptyMap(),
        playlists: FakePlaylists = FakePlaylists(),
        clockMs: Long = now,
    ) = HomeDashboardViewModel(FakeLibrary(songs), FakeStats(stats), Clock { clockMs }, playlists, FakeFavorites(favorites))

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    @Test fun dustOffListsLovedSongsSilentForNinetyDaysAndHidesTheRest() {
        val songs = (1L..5L).map { song(it) }
        val stats = StatsSnapshot(
            songs = mapOf(
                1L to SongStats(plays = 9, lastPlayedAtMs = now - 120 * day), // loved, dormant
                2L to SongStats(plays = 9, lastPlayedAtMs = now - 10 * day), // loved, recently played
                3L to SongStats(plays = 1, lastPlayedAtMs = now - 200 * day), // favourite below
                4L to SongStats(plays = 2, lastPlayedAtMs = now - 200 * day), // not loved enough
                5L to SongStats(plays = 20), // never has a last play date
            ),
        )
        val model = vm(songs, stats, favorites = mapOf(3L to 1L))
        val result = await { model.dustOff.first { it.isNotEmpty() } }
        assertEquals(listOf(1L, 3L), result.map { it.id }) // most plays first
    }

    @Test fun dustOffTurnsOnExactlyAtTheNinetyDayEdge() {
        val songs = listOf(song(1), song(2))
        val stats = StatsSnapshot(
            songs = mapOf(
                1L to SongStats(plays = 6, lastPlayedAtMs = now - DustOff.DORMANT_MS),
                2L to SongStats(plays = 6, lastPlayedAtMs = now - DustOff.DORMANT_MS + 1),
            ),
        )
        val result = await { vm(songs, stats).dustOff.first { it.isNotEmpty() } }
        assertEquals(listOf(1L), result.map { it.id })
    }

    @Test fun jumpBackShowsTheThreeMostRecentAlbumsNewestFirst() {
        val songs = (1L..4L).map { song(it, album = "Album $it") } + song(5, album = "")
        val stats = StatsSnapshot(
            songs = mapOf(
                1L to SongStats(plays = 1, lastPlayedAtMs = now - 4 * day),
                2L to SongStats(plays = 1, lastPlayedAtMs = now - 1 * day),
                3L to SongStats(plays = 1, lastPlayedAtMs = now - 3 * day),
                4L to SongStats(plays = 1, lastPlayedAtMs = now - 2 * day),
                5L to SongStats(plays = 1, lastPlayedAtMs = now), // blank album names are skipped
            ),
        )
        val result = await { vm(songs, stats).jumpBack.first { it.isNotEmpty() } }
        assertEquals(listOf("Album 2", "Album 4", "Album 3"), result.map { it.albumName })
    }

    @Test fun timeMixSlotFollowsTheLocalHourOfTheClock() {
        // 09:30 local and 23:15 local on the same fixed day, whatever zone the CI machine uses
        val zone = ZoneId.systemDefault()
        val morning = java.time.LocalDate.of(2027, 1, 15).atTime(9, 30).atZone(zone).toInstant().toEpochMilli()
        val night = java.time.LocalDate.of(2027, 1, 15).atTime(23, 15).atZone(zone).toInstant().toEpochMilli()
        assertEquals(9, Instant.ofEpochMilli(morning).atZone(zone).hour)
        val m = await { vm(listOf(song(1)), clockMs = morning).timeMix.first { it != null } }
        assertEquals(TimeOfDayMix.Slot.Morning, m?.slot)
        val n = await { vm(listOf(song(1)), clockMs = night).timeMix.first { it != null } }
        assertEquals(TimeOfDayMix.Slot.Night, n?.slot)
    }

    @Test fun favouritesAreOrderedMostRecentlyFavouritedFirstAndSkipMissingSongs() {
        val songs = (1L..3L).map { song(it) }
        val favs = mapOf(1L to 100L, 3L to 300L, 2L to 200L, 99L to 999L)
        val result = await { vm(songs, favorites = favs).favoriteSongs.first { it.isNotEmpty() } }
        assertEquals(listOf(3L, 2L, 1L), result.map { it.id })
    }

    @Test fun playlistQuickActionEnablesOnceAPlaylistResolvesToALibrarySong() {
        val playlists = FakePlaylists(listOf(Playlist("p0", "Ghosts", songIds = listOf(500L))))
        val model = vm(listOf(song(1)), playlists = playlists)
        playlists.state.value = listOf(Playlist("p0", "Ghosts", songIds = listOf(500L)), Playlist("p1", "Real", songIds = listOf(9L, 1L)))
        assertEquals(true, await { model.hasPlayablePlaylist.first { it } })
    }

    @Test fun randomTargetIsNullForAnEmptyLibraryAndResolvesPlaylistsToLibrarySongsOnly() {
        assertNull(await { vm(emptyList()).randomTarget(LibraryTab.Songs) })
        assertNull(await { vm(emptyList()).randomTarget(LibraryTab.Albums) })

        val playlists = FakePlaylists(
            listOf(Playlist("empty", "Gone", songIds = listOf(404L)), Playlist("p1", "Real", songIds = listOf(404L, 2L, 1L))),
        )
        val target = await { vm(listOf(song(1), song(2)), playlists = playlists).randomTarget(LibraryTab.Playlists) }
        assertNotNull(target)
        assertEquals("p1", target.playlistId) // the playlist with nothing playable is never picked
        assertEquals(listOf(2L, 1L), target.songs.map { it.id }) // playlist order, missing ids dropped
    }

    @Test fun randomSongTargetHasNoPlaylistId() {
        val target = await { vm(listOf(song(1), song(2))).randomTarget(LibraryTab.Songs) }
        assertNotNull(target)
        assertNull(target.playlistId)
        assertEquals(2, target.songs.size)
    }
}

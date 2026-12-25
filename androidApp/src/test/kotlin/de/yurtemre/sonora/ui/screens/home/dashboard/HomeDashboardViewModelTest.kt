package de.yurtemre.sonora.ui.screens.home.dashboard

import de.yurtemre.sonora.shared.library.DustOff
import de.yurtemre.sonora.shared.library.TimeOfDayMix
import de.yurtemre.sonora.shared.model.HomeShelf
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import de.yurtemre.sonora.shared.repo.api.SongStats
import de.yurtemre.sonora.testing.FakeFavorites
import de.yurtemre.sonora.testing.FakeLibrary
import de.yurtemre.sonora.testing.FakePlaylists
import de.yurtemre.sonora.testing.FakeStats
import de.yurtemre.sonora.ui.navigation.LibraryTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
 * What the home screens are made of (dust off, shelves, time-of-day mix, favourites, playlists)
 * with fake repositories and a fixed clock. The view model's main and compute dispatcher is one
 * [UnconfinedTestDispatcher], so every flow runs inline on the test thread (no real threads, no waiting); the timeout
 * in [await] only turns a missing emission into a failure instead of a hang.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeDashboardViewModelTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_800_000_000_000L

    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun song(id: Long, title: String = "T$id", album: String = "Album $id", artist: String = "Artist") =
        Song(id = id, title = title, artist = artist, album = album, durationMs = 180_000, filePath = "/m/$id.mp3")

    private fun vm(
        songs: List<Song>,
        stats: StatsSnapshot = StatsSnapshot(),
        favorites: Map<Long, Long> = emptyMap(),
        playlists: FakePlaylists = FakePlaylists(),
        clockMs: Long = now,
    ) = HomeDashboardViewModel(FakeLibrary(songs), FakeStats(stats), Clock { clockMs }, playlists, FakeFavorites(favorites), compute = dispatcher)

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
        val result = await { model.home.first { it != null }!!.dustOff }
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
        val result = await { vm(songs, stats).home.first { it != null }!!.dustOff }
        assertEquals(listOf(1L), result.map { it.id })
    }

    @Test fun goOnShowsTheAlbumsPlayedLatestFirst() {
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
        val result = await { vm(songs, stats).home.first { it != null }!!.shelves.getValue(HomeShelf.GoOn) }
        assertEquals(listOf("Album 2", "Album 4", "Album 3", "Album 1"), result.map { it.album.name })
    }

    @Test fun timeMixSlotFollowsTheLocalHourOfTheClock() {
        // 09:30 local and 23:15 local on the same fixed day, whatever zone the CI machine uses
        val zone = ZoneId.systemDefault()
        val morning = java.time.LocalDate.of(2027, 1, 15).atTime(9, 30).atZone(zone).toInstant().toEpochMilli()
        val night = java.time.LocalDate.of(2027, 1, 15).atTime(23, 15).atZone(zone).toInstant().toEpochMilli()
        assertEquals(9, Instant.ofEpochMilli(morning).atZone(zone).hour)
        val m = await { vm(listOf(song(1)), clockMs = morning).home.first { it != null } }
        assertEquals(TimeOfDayMix.Slot.Morning, m?.slot)
        val n = await { vm(listOf(song(1)), clockMs = night).home.first { it != null } }
        assertEquals(TimeOfDayMix.Slot.Night, n?.slot)
    }

    @Test fun favouritesAreOrderedMostRecentlyFavouritedFirstAndSkipMissingSongs() {
        val songs = (1L..3L).map { song(it) }
        val favs = mapOf(1L to 100L, 3L to 300L, 2L to 200L, 99L to 999L)
        val result = await { vm(songs, favorites = favs).home.first { it != null }!!.favorites }
        assertEquals(listOf(3L, 2L, 1L), result.map { it.id })
    }

    @Test fun playlistsAppearOnceTheyResolveToALibrarySong() {
        val playlists = FakePlaylists(listOf(Playlist("p0", "Ghosts", songIds = listOf(500L))))
        val model = vm(listOf(song(1)), playlists = playlists)
        playlists.state.value = listOf(Playlist("p0", "Ghosts", songIds = listOf(500L)), Playlist("p1", "Real", songIds = listOf(9L, 1L)))
        assertEquals(listOf("p1"), await { model.home.first { !it?.playlists.isNullOrEmpty() }!!.playlists.map { it.id } })
    }

    /** A record must not move away under the finger because a song on it was just counted as played. */
    @Test fun theOrderOnlyChangesOnAVisit() {
        val stats = FakeStats(StatsSnapshot(mapOf(1L to SongStats(plays = 1, lastPlayedAtMs = now - day), 2L to SongStats(plays = 1, lastPlayedAtMs = now - 2 * day))))
        val model = HomeDashboardViewModel(FakeLibrary(listOf(song(1), song(2))), stats, Clock { now }, FakePlaylists(), FakeFavorites(), compute = dispatcher)
        fun order() = model.home.value?.shelves?.get(HomeShelf.GoOn)?.map { it.album.name }
        await {
            model.home.first { it != null }
            assertEquals(listOf("Album 1", "Album 2"), order())
            stats.state.value = StatsSnapshot(mapOf(1L to SongStats(plays = 1, lastPlayedAtMs = now - day), 2L to SongStats(plays = 2, lastPlayedAtMs = now)))
            assertEquals(listOf("Album 1", "Album 2"), order())
            model.visit()
            model.home.first { it?.shelves?.get(HomeShelf.GoOn)?.first()?.album?.name == "Album 2" }
        }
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

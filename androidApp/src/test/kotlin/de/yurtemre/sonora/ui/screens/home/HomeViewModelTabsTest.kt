package de.yurtemre.sonora.ui.screens.home

import androidx.lifecycle.viewModelScope
import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.SongStats
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.testing.FakeLibrary
import de.yurtemre.sonora.testing.FakePlaylists
import de.yurtemre.sonora.testing.FakeStats
import de.yurtemre.sonora.testing.MemoryDataStore
import de.yurtemre.sonora.testing.RecordingPlayback
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.screens.home.dashboard.SEARCH_DEBOUNCE_MS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The Home library tabs of [HomeViewModel]: the debounced tab query, each tab's results and sort, the header Shuffle
 * inside the debounce window and the play-count subscription. Everything runs on one [StandardTestDispatcher] (the
 * view model's main and compute dispatcher), so the debounce is driven by virtual time only.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTabsTest {
    private val dispatcher = StandardTestDispatcher()
    private val models = mutableListOf<HomeViewModel>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() {
        models.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }

    private fun song(id: Long, title: String, artist: String, album: String) =
        Song(id = id, title = title, artist = artist, album = album, durationMs = id * 60_000, filePath = "/m/$id.mp3")

    private val library = listOf(
        song(1, "Alpha", "Ann", "Abbey"),
        song(2, "Beta", "Ben", "Blue"),
        song(3, "Gamma", "Ann", "Abbey"),
        song(4, "Delta", "Cat", "Cold"),
    )

    private val playlists = listOf(
        Playlist("p1", "Road trip", songIds = listOf(2L, 1L, 99L)), // 99 is not in the library
        Playlist("p2", "Chill", songIds = listOf(3L)),
        Playlist("p3", "Morning", songIds = listOf(4L, 1L)),
    )

    private val settings = SettingsRepository(MemoryDataStore())

    /** A view model whose library has loaded (the eager tab flows have run once). */
    private fun TestScope.vm(stats: FakeStats = FakeStats()): HomeViewModel {
        val vm = HomeViewModel(FakeLibrary(library), FakePlaylists(playlists), settings, stats, compute = dispatcher)
        models += vm
        runCurrent()
        return vm
    }

    private fun HomeTabState.ids() = songs.map { it.id }
    private fun List<AlbumGroup>.names() = map { it.name }

    // ---- Debounced tab query ----

    @Test fun tabsLoadEverythingForTheBlankQuery() = runTest(dispatcher) {
        val vm = vm()
        assertTrue(vm.songs.value.loaded)
        assertEquals(listOf(1L, 2L, 4L, 3L), vm.songs.value.ids()) // by title: Alpha, Beta, Delta, Gamma
        assertEquals(4, vm.songs.value.totalCount)
        assertEquals(listOf("Abbey", "Blue", "Cold"), vm.albums.value.albums.names())
        assertEquals(listOf("Ann", "Ben", "Cat"), vm.artists.value.artists.map { it.name })
        assertEquals(listOf("Chill", "Morning", "Road trip"), vm.playlists.value.playlists.map { it.name })
    }

    @Test fun typedQueryWaitsForTheDebounceOnEveryTab() = runTest(dispatcher) {
        val vm = vm()
        vm.setQuery("beta")
        assertEquals("beta", vm.query.value) // the field updates at once
        advanceTimeBy(SEARCH_DEBOUNCE_MS - 1)
        runCurrent()
        for (tab in LibraryTab.entries) assertEquals("", vm.stateFor(tab).value.query, "$tab before the debounce")
        assertEquals(4, vm.songs.value.count)
        advanceTimeBy(2)
        runCurrent()
        for (tab in LibraryTab.entries) assertEquals("beta", vm.stateFor(tab).value.query, "$tab after the debounce")
        assertEquals(listOf(2L), vm.songs.value.ids())
        assertEquals(4, vm.songs.value.totalCount) // the unfiltered size stays
    }

    @Test fun blankQueryAppliesAtOnce() = runTest(dispatcher) {
        val vm = vm()
        vm.setQuery("beta")
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        assertEquals(listOf(2L), vm.songs.value.ids())
        vm.setQuery("")
        runCurrent() // no time passes
        assertEquals("", vm.songs.value.query)
        assertEquals(4, vm.songs.value.count)
    }

    @Test fun clearingTheFieldInsideTheWindowNeverMatchesTheTypedQuery() = runTest(dispatcher) {
        val vm = vm()
        val seen = mutableListOf<String>()
        backgroundScope.launchCollect(vm) { seen += it.query }
        vm.setQuery("beta")
        advanceTimeBy(SEARCH_DEBOUNCE_MS / 2)
        vm.setQuery("")
        advanceUntilIdle()
        assertFalse("beta" in seen)
        assertEquals("", vm.songs.value.query)
    }

    @Test fun burstOfKeystrokesMatchesOnlyTheLastQuery() = runTest(dispatcher) {
        val vm = vm()
        val seen = mutableListOf<String>()
        backgroundScope.launchCollect(vm) { seen += it.query }
        runCurrent()
        seen.clear()
        for (q in listOf("c", "co", "col", "cold")) {
            vm.setQuery(q)
            advanceTimeBy(SEARCH_DEBOUNCE_MS / 5)
        }
        advanceUntilIdle()
        assertEquals(listOf("cold"), seen.distinct())
        assertEquals(listOf(4L), vm.songs.value.ids())
    }

    // ---- Results and sort per tab ----

    @Test fun songsTabFollowsItsSort() = runTest(dispatcher) {
        val vm = vm()
        vm.setSort(LibraryTab.Songs, "title", ascending = false)
        runCurrent()
        assertEquals(TabSort("title", false), vm.songs.value.sort)
        assertEquals(listOf(3L, 4L, 2L, 1L), vm.songs.value.ids())
        vm.setSort(LibraryTab.Songs, "duration", ascending = true)
        runCurrent()
        assertEquals(listOf(1L, 2L, 3L, 4L), vm.songs.value.ids())
    }

    @Test fun albumsTabFiltersSortsAndListsItsSongs() = runTest(dispatcher) {
        val vm = vm()
        assertEquals(listOf(1L, 3L, 2L, 4L), vm.albums.value.songs.map { it.id }) // Abbey's songs, then Blue, Cold
        vm.setSort(LibraryTab.Albums, "name", ascending = false)
        runCurrent()
        assertEquals(TabSort("name", false), vm.albums.value.sort)
        assertEquals(listOf("Cold", "Blue", "Abbey"), vm.albums.value.albums.names())
        vm.setQuery("abbey")
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        val state = vm.albums.value
        assertEquals(listOf("Abbey"), state.albums.names())
        assertEquals(listOf(1L, 3L), state.songs.map { it.id })
        assertEquals(1, state.count)
        assertEquals(3, state.totalCount)
        assertEquals(4 * 60_000L, state.totalDurationMs) // 1 + 3 minutes
    }

    @Test fun artistsTabFiltersAndSorts() = runTest(dispatcher) {
        val vm = vm()
        vm.setSort(LibraryTab.Artists, "songs", ascending = false)
        runCurrent()
        assertEquals("Ann", vm.artists.value.artists.first().name) // two songs
        vm.setSort(LibraryTab.Artists, "name", ascending = false)
        runCurrent()
        assertEquals(listOf("Cat", "Ben", "Ann"), vm.artists.value.artists.map { it.name })
        vm.setQuery("ben")
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        assertEquals(listOf("Ben"), vm.artists.value.artists.map { it.name })
        assertEquals(listOf(2L), vm.artists.value.songs.map { it.id })
        assertEquals(3, vm.artists.value.totalCount)
    }

    @Test fun playlistsTabFiltersSortsAndKnowsTheLibrary() = runTest(dispatcher) {
        val vm = vm()
        assertEquals(setOf(1L, 2L, 3L, 4L), vm.playlists.value.librarySongIds)
        vm.setSort(LibraryTab.Playlists, "songs", ascending = false)
        runCurrent()
        // songs in the library: Road trip 2 (99 is missing), Morning 2, Chill 1; ties by name
        assertEquals(listOf("Road trip", "Morning", "Chill"), vm.playlists.value.playlists.map { it.name })
        vm.setQuery("road")
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        assertEquals(listOf("Road trip"), vm.playlists.value.playlists.map { it.name })
        assertEquals(3, vm.playlists.value.totalCount)
    }

    // ---- Header Shuffle ----

    @Test fun shuffleInsideTheDebounceWindowUsesTheTypedQuery() = runTest(dispatcher) {
        val vm = vm()
        val playback = RecordingPlayback()
        vm.setQuery("beta")
        vm.shuffleTab(LibraryTab.Songs, playback)
        runCurrent() // no time passes: the tab still shows the blank query
        assertEquals("", vm.songs.value.query)
        assertEquals(listOf(2L), playback.calls.single().songs.map { it.id })
        assertTrue(playback.calls.single().shuffled)
    }

    @Test fun shuffleInsideTheWindowOnEachTab() = runTest(dispatcher) {
        val vm = vm()
        val playback = RecordingPlayback()
        vm.setQuery("cold")
        vm.shuffleTab(LibraryTab.Albums, playback)
        runCurrent()
        vm.setQuery("ann")
        vm.shuffleTab(LibraryTab.Artists, playback)
        runCurrent()
        vm.setQuery("road")
        vm.shuffleTab(LibraryTab.Playlists, playback)
        runCurrent()
        assertEquals(
            listOf(setOf(4L), setOf(1L, 3L), setOf(1L, 2L)), // Road trip: only its library songs
            playback.calls.map { c -> c.songs.map { it.id }.toSet() },
        )
        assertTrue(playback.calls.all { it.shuffled })
    }

    @Test fun shuffleAfterTheDebounceReusesTheShownSongs() = runTest(dispatcher) {
        val vm = vm()
        val playback = RecordingPlayback()
        vm.setQuery("abbey")
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        vm.shuffleTab(LibraryTab.Albums, playback)
        runCurrent()
        assertSame(vm.albums.value.songs, playback.calls.single().songs)
    }

    @Test fun shuffleWithNoResultsPlaysNothing() = runTest(dispatcher) {
        val vm = vm()
        val playback = RecordingPlayback()
        vm.setQuery("zzz")
        for (tab in LibraryTab.entries) vm.shuffleTab(tab, playback)
        advanceUntilIdle()
        assertTrue(playback.calls.isEmpty())
    }

    @Test fun shuffleInsideTheWindowKeepsThePlaysOrder() = runTest(dispatcher) {
        val stats = FakeStats(plays(1L to 1, 3L to 3))
        val vm = vm(stats)
        vm.setSort(LibraryTab.Songs, "plays", ascending = false)
        runCurrent()
        vm.setQuery("ann")
        assertEquals(listOf(3L, 1L), vm.currentSongs(LibraryTab.Songs).map { it.id }) // equally relevant: most played first
    }

    // ---- Play counts only for the Plays sort ----

    private fun plays(vararg counts: Pair<Long, Int>) =
        StatsSnapshot(songs = counts.associate { (id, n) -> id to SongStats(plays = n) })

    @Test fun statsAreCollectedOnlyWhileSortingByPlays() = runTest(dispatcher) {
        val stats = FakeStats(plays(1L to 1, 2L to 5, 3L to 3))
        val vm = vm(stats)
        assertEquals(0, stats.state.subscriptionCount.value)
        assertTrue(vm.songs.value.playCounts.isEmpty())

        vm.setSort(LibraryTab.Songs, "plays", ascending = false)
        runCurrent()
        assertEquals(1, stats.state.subscriptionCount.value)
        assertEquals(listOf(2L, 3L, 1L, 4L), vm.songs.value.ids()) // most played first, unplayed last
        assertEquals(mapOf(1L to 1, 2L to 5, 3L to 3), vm.songs.value.playCounts)

        stats.state.value = plays(1L to 9)
        runCurrent()
        assertEquals(1L, vm.songs.value.ids().first())

        vm.setSort(LibraryTab.Songs, "title", ascending = true)
        runCurrent()
        assertEquals(0, stats.state.subscriptionCount.value)
        assertTrue(vm.songs.value.playCounts.isEmpty())
    }

    @Test fun statsChangesDoNotRerunTheSongsTabOutsideThePlaysSort() = runTest(dispatcher) {
        val stats = FakeStats()
        val vm = vm(stats)
        val before = vm.songs.value
        stats.state.value = plays(2L to 7)
        advanceUntilIdle()
        assertSame(before, vm.songs.value)
    }

    @Test fun choosingPlaysWithoutADirectionSortsMostPlayedFirst() = runTest(dispatcher) {
        val vm = vm(FakeStats(plays(4L to 2)))
        vm.setSort(LibraryTab.Songs, "plays")
        runCurrent()
        assertEquals(TabSort("plays", false), vm.songs.value.sort)
        assertEquals(4L, vm.songs.value.ids().first())
        vm.setSort(LibraryTab.Songs, "title")
        runCurrent()
        assertEquals(TabSort("title", true), vm.songs.value.sort) // leaving plays goes back to ascending
    }

    // ---- HomeTabState and GroupSongs ----

    @Test fun groupSongsListsTheGroupsSongsInOrder() {
        val groups = listOf(library.take(2), emptyList(), library.drop(2))
        val songs = GroupSongs(groups) { it }
        assertEquals(4, songs.size)
        assertEquals(library, songs.toList())
        assertEquals(library.map { it.id }, songs.iterator().asSequence().map { it.id }.toList())
        assertEquals(library[2], songs[2])
        assertEquals(10 * 60_000L, HomeTabState(LibraryTab.Albums, songs = songs).totalDurationMs)
    }

    @Test fun groupSongsAreEqualOnlyToThemselves() {
        val groups = listOf(library)
        val a = GroupSongs(groups) { it }
        val b = GroupSongs(groups) { it }
        assertEquals(a, a)
        assertNotEquals<Any>(a, b)
        assertEquals(System.identityHashCode(a), a.hashCode())
    }

    @Test fun tabStateEqualityFollowsTheGroupSongsInstance() {
        val albums = listOf(AlbumGroup("Abbey", "Ann", library.take(1)))
        val songs = GroupSongs(albums) { it.songs }
        val state = HomeTabState(LibraryTab.Albums, "q", albums = albums, songs = songs, loaded = true)
        assertEquals(state, state.copy())
        assertEquals(state.hashCode(), state.copy().hashCode())
        assertNotEquals(state, state.copy(songs = GroupSongs(albums) { it.songs }))
        assertEquals(1, state.count)
    }
}

/** Collects [HomeViewModel.songs] into [onEach] until the test ends. */
private fun CoroutineScope.launchCollect(vm: HomeViewModel, onEach: (HomeTabState) -> Unit) =
    launch(start = CoroutineStart.UNDISPATCHED) { vm.songs.collect { onEach(it) } }

package de.yurtemre.sonora.ui.screens.home.dashboard

import androidx.lifecycle.viewModelScope
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.testing.FakeFavorites
import de.yurtemre.sonora.testing.FakeLibrary
import de.yurtemre.sonora.testing.FakePlaylists
import de.yurtemre.sonora.testing.FakeStats
import de.yurtemre.sonora.testing.PlayCall
import de.yurtemre.sonora.testing.RecordingPlayback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Home search Play / Shuffle ([HomeDashboardViewModel.playResults]) and [HomeDashboardViewModel.resultsFor], which
 * skips the debounce when the shown results belong to an older query. Runs on virtual time only.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeSearchPlayTest {
    private val dispatcher = StandardTestDispatcher()
    private val models = mutableListOf<HomeDashboardViewModel>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() {
        models.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }

    private fun song(id: Long, title: String) =
        Song(id = id, title = title, artist = "Artist", album = "Album", durationMs = 1000L, filePath = "/$id.mp3")

    private val songs = listOf(song(1, "Alpha"), song(2, "Beta"), song(3, "Better"), song(4, "Gamma"))

    private fun TestScope.vm(): HomeDashboardViewModel {
        val vm = HomeDashboardViewModel(FakeLibrary(songs), FakeStats(), Clock { 0L }, FakePlaylists(), FakeFavorites(), compute = dispatcher)
        models += vm
        runCurrent()
        return vm
    }

    /** Keeps [HomeDashboardViewModel.searchResults] subscribed (it is lazy) until the test ends. */
    private fun TestScope.subscribe(vm: HomeDashboardViewModel) {
        backgroundScope.launch { vm.searchResults.collect {} }
        runCurrent()
    }

    @Test fun resultsForComputesWhenNothingIsShown() = runTest(dispatcher) {
        val vm = vm()
        assertNull(vm.searchResults.value) // nobody subscribed: no shown results
        assertEquals(listOf(2L, 3L), vm.resultsFor("bet").map { it.id })
        assertEquals(listOf(1L, 2L, 3L, 4L), vm.resultsFor("").map { it.id }) // blank: every song by title
    }

    @Test fun resultsForReusesTheShownResultsOfTheSameQuery() = runTest(dispatcher) {
        val vm = vm()
        subscribe(vm)
        vm.setQuery("bet")
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        val shown = vm.searchResults.value!!
        assertEquals("bet", shown.query)
        assertSame(shown.songs, vm.resultsFor("bet"))
    }

    @Test fun resultsForSkipsTheDebounceForANewerQuery() = runTest(dispatcher) {
        val vm = vm()
        subscribe(vm)
        vm.setQuery("gamma")
        runCurrent() // inside the debounce window: still the blank query's results
        assertEquals("", vm.searchResults.value?.query)
        assertEquals(listOf(4L), vm.resultsFor("gamma").map { it.id })
    }

    @Test fun playPlaysFromTheFirstResult() = runTest(dispatcher) {
        val vm = vm()
        val playback = RecordingPlayback()
        vm.playResults("bet", shuffle = false, playback) { it }
        runCurrent()
        val call = playback.calls.single()
        assertEquals(PlayCall(false, call.songs, songs[1]), call)
        assertEquals(listOf(2L, 3L), call.songs.map { it.id })
    }

    @Test fun shuffleShufflesTheFilteredResults() = runTest(dispatcher) {
        val vm = vm()
        val playback = RecordingPlayback()
        vm.playResults("bet", shuffle = true, playback) { list -> list.filter { it.id == 3L } }
        runCurrent()
        val call = playback.calls.single()
        assertTrue(call.shuffled)
        assertEquals(listOf(3L), call.songs.map { it.id })
    }

    @Test fun nothingPlaysWhenTheFilterLeavesNoSongs() = runTest(dispatcher) {
        val vm = vm()
        val playback = RecordingPlayback()
        vm.playResults("bet", shuffle = false, playback) { emptyList() }
        vm.playResults("zzz", shuffle = true, playback) { it }
        runCurrent()
        assertTrue(playback.calls.isEmpty())
    }
}

package de.yurtemre.sonora.ui.screens.home.dashboard

import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class HomeSearchFlowTest {
    private val songs = listOf(song(1, "Alpha"), song(2, "Beta"), song(3, "Gamma"))

    private fun song(id: Long, title: String) =
        Song(id = id, title = title, artist = "Artist", album = "Album", durationMs = 1000L, filePath = "/$id.mp3")

    @Test fun blankQueryListsEverySongImmediately() = runTest {
        var latest: List<Song> = emptyList()
        val job = launch {
            searchResultsFlow(flowOf(songs), MutableStateFlow(""), MutableStateFlow(true)).collect { latest = it }
        }
        runCurrent()
        assertEquals(3, latest.size)
        job.cancel()
    }

    @Test fun typedQueryWaitsForTheDebounce() = runTest {
        val query = MutableStateFlow("")
        var latest: List<Song> = emptyList()
        val job = launch {
            searchResultsFlow(flowOf(songs), query, MutableStateFlow(true)).collect { latest = it }
        }
        runCurrent()
        query.value = "beta"
        advanceTimeBy(SEARCH_DEBOUNCE_MS - 1)
        runCurrent()
        assertEquals(3, latest.size) // not matched yet
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf(2L), latest.map { it.id })
        job.cancel()
    }

    @Test fun burstOfKeystrokesMatchesOnlyTheLastQuery() = runTest {
        val query = MutableStateFlow("")
        val seen = mutableListOf<List<Long>>()
        val job = launch {
            searchResultsFlow(flowOf(songs), query, MutableStateFlow(true)).collect { seen += it.map { s -> s.id } }
        }
        runCurrent()
        seen.clear()
        for (q in listOf("b", "be", "bet", "beta")) {
            query.value = q
            advanceTimeBy(50)
            runCurrent()
        }
        advanceUntilIdle()
        assertEquals(listOf(listOf(2L)), seen)
        job.cancel()
    }

    @Test fun inactivePanelDoesNoWork() = runTest {
        val active = MutableStateFlow(false)
        var latest: List<Song>? = null
        val job = launch {
            searchResultsFlow(flowOf(songs), MutableStateFlow(""), active).collect { latest = it }
        }
        runCurrent()
        assertEquals(emptyList(), latest)
        active.value = true
        runCurrent()
        assertEquals(3, latest?.size)
        job.cancel()
    }
}

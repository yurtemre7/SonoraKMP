package de.yurtemre.sonora.ui.screens.home.dashboard

import de.yurtemre.sonora.shared.library.LibrarySearchIndex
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
            searchResultsFlow(flowOf(LibrarySearchIndex(songs)), MutableStateFlow(""), MutableStateFlow(true)).collect { latest = it?.songs.orEmpty() }
        }
        runCurrent()
        assertEquals(3, latest.size)
        job.cancel()
    }

    @Test fun typedQueryWaitsForTheDebounce() = runTest {
        val query = MutableStateFlow("")
        var latest: List<Song> = emptyList()
        val job = launch {
            searchResultsFlow(flowOf(LibrarySearchIndex(songs)), query, MutableStateFlow(true)).collect { latest = it?.songs.orEmpty() }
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
            searchResultsFlow(flowOf(LibrarySearchIndex(songs)), query, MutableStateFlow(true)).collect { r -> if (r != null) seen += r.songs.map { s -> s.id } }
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
        val seen = mutableListOf<SearchResults?>()
        val job = launch {
            searchResultsFlow(flowOf(LibrarySearchIndex(songs)), MutableStateFlow(""), active).collect { seen += it }
        }
        runCurrent()
        assertEquals(listOf<SearchResults?>(null), seen) // loading, never an empty "no results" list
        active.value = true
        runCurrent()
        assertEquals(3, seen.last()?.songs?.size)
        active.value = false
        runCurrent()
        assertEquals(null, seen.last())
        job.cancel()
    }

    @Test fun resultsCarryTheQueryTheyWereMatchedFor() = runTest {
        val query = MutableStateFlow("")
        var latest: SearchResults? = null
        val job = launch {
            searchResultsFlow(flowOf(LibrarySearchIndex(songs)), query, MutableStateFlow(true)).collect { latest = it }
        }
        runCurrent()
        assertEquals("", latest?.query)
        query.value = "gam"
        runCurrent()
        assertEquals("", latest?.query) // still the previous query's results during the debounce
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        assertEquals(SearchResults("gam", listOf(songs[2])), latest)
        job.cancel()
    }

    @Test fun podcastsAreFoundApartAndOnlyWhenSomethingWasTyped() = runTest {
        val query = MutableStateFlow("")
        var latest: SearchResults? = null
        val job = launch {
            searchResultsFlow(flowOf(LibrarySearchIndex(songs)), query, MutableStateFlow(true), flowOf(listOf(song(9, "Beta hour"), song(8, "Other show"))))
                .collect { latest = it }
        }
        runCurrent()
        assertEquals(emptyList<Song>(), latest?.podcasts)
        query.value = "beta"
        advanceUntilIdle()
        assertEquals(listOf(2L) to listOf(9L), latest?.songs?.map { it.id } to latest?.podcasts?.map { it.id })
        job.cancel()
    }
}

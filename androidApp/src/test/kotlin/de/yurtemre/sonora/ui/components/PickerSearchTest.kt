package de.yurtemre.sonora.ui.components

import de.yurtemre.sonora.shared.library.SearchMatcher
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.screens.home.dashboard.SEARCH_DEBOUNCE_MS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class PickerSearchTest {
    private fun song(id: Long, title: String, artist: String = "Artist", album: String = "Album") =
        Song(id = id, title = title, artist = artist, album = album, durationMs = 1000L, filePath = "/$id.mp3")

    private val library = listOf(
        song(1, "Halo", artist = "Beyoncé"),
        song(2, "Come Together", artist = "The Beatles", album = "Abbey Road"),
        song(3, "Abbey", artist = "Someone"),
        song(4, "Single Ladies", artist = "Beyoncé"),
    )

    @Test fun blankQueryListsEverythingAtOnceInSourceOrder() = runTest {
        var latest: List<Long>? = null
        val job = launch {
            pickerSearchFlow(MutableStateFlow(library), MutableStateFlow("")) { SearchMatcher.songs(it) }.collect { latest = it.map { s -> s.id } }
        }
        runCurrent()
        assertEquals(listOf(1L, 2L, 3L, 4L), latest)
        job.cancel()
    }

    @Test fun usesTheSharedMatcherAfterTheDebounce() = runTest {
        val query = MutableStateFlow("")
        var latest: List<Long>? = null
        val job = launch {
            pickerSearchFlow(MutableStateFlow(library), query) { SearchMatcher.songs(it) }.collect { latest = it.map { s -> s.id } }
        }
        runCurrent()
        query.value = "beyonce"
        advanceTimeBy(SEARCH_DEBOUNCE_MS - 1)
        runCurrent()
        assertEquals(listOf(1L, 2L, 3L, 4L), latest) // previous results stay until the debounce ends
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf(1L, 4L), latest) // accent-folded, ties in source order
        query.value = "abbey beatles"
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        assertEquals(listOf(2L), latest) // AND of terms across fields
        job.cancel()
    }

    @Test fun burstOfKeystrokesMatchesOnlyTheLastQuery() = runTest {
        val query = MutableStateFlow("")
        val seen = mutableListOf<List<Long>>()
        val job = launch {
            pickerSearchFlow(MutableStateFlow(library), query) { SearchMatcher.songs(it) }.collect { seen += it.map { s -> s.id } }
        }
        runCurrent()
        seen.clear()
        for (q in listOf("s", "si", "sin", "single")) {
            query.value = q
            advanceTimeBy(50)
            runCurrent()
        }
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        assertEquals(listOf(listOf(4L)), seen)
        job.cancel()
    }

    @Test fun newSourceIsPreparedOnceAndAppliesAtOnce() = runTest {
        val source = MutableStateFlow(library to emptySet<Long>())
        val query = MutableStateFlow("beyonce")
        var prepared = 0
        var latest: List<Long>? = null
        val job = launch {
            pickerSearchFlow(source, query) { (all, hidden) ->
                prepared++
                SearchMatcher.songs(all.filter { it.id !in hidden })
            }.collect { latest = it.map { s -> s.id } }
        }
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        assertEquals(listOf(1L, 4L), latest)
        source.value = library to setOf(1L)
        runCurrent()
        assertEquals(listOf(4L), latest)
        query.value = "single"
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        assertEquals(listOf(4L), latest)
        assertEquals(2, prepared) // folded per source, not per keystroke
        job.cancel()
    }
}

package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals

class SearchFiltersTest {
    private fun song(id: Long, path: String = "/music/$id.mp3", hasLyrics: Boolean = false) = Song(
        id = id,
        title = "Song $id",
        artist = "Artist",
        album = "Album",
        durationMs = 180_000L,
        filePath = path,
        hasLyrics = hasLyrics,
    )

    @Test
    fun searchHistory_dedupesMovesToFrontAndCaps() {
        var h = emptyList<String>()
        h = SearchHistory.record(h, "  Radiohead ")
        h = SearchHistory.record(h, "Daft Punk")
        h = SearchHistory.record(h, "radiohead")
        assertEquals(listOf("radiohead", "Daft Punk"), h)

        val serialized = SearchHistory.serialize(h)
        assertEquals(h, SearchHistory.parse(serialized))

        val removed = SearchHistory.remove(h, "DAFT PUNK")
        assertEquals(listOf("radiohead"), removed)
    }

    @Test
    fun searchHistory_dedupesEntriesThatSearchAlike() {
        var h = emptyList<String>()
        h = SearchHistory.record(h, "Beyonce")
        h = SearchHistory.record(h, "Beyoncé")
        assertEquals(listOf("Beyoncé"), h)
        assertEquals(listOf("ışık"), SearchHistory.parse("ışık\nISIK"))
        assertEquals(emptyList(), SearchHistory.remove(h, "BEYONCE"))
    }

    @Test
    fun searchFilters_combinesMultipleActiveChips() {
        val songs = listOf(
            song(1, "/music/1.flac", hasLyrics = true),
            song(2, "/music/2.mp3", hasLyrics = true),
            song(3, "/music/3.wav", hasLyrics = false),
            song(4, "/music/4.flac", hasLyrics = true),
        )
        val filtered = SearchFilters.apply(
            songs = songs,
            active = setOf(SearchQuickFilter.Favorites, SearchQuickFilter.Lossless, SearchQuickFilter.HasLyrics, SearchQuickFilter.NeverPlayed),
            favoriteIds = setOf(1L, 2L, 4L),
            playedSongIds = setOf(4L),
        )
        assertEquals(listOf(1L), filtered.map { it.id })
    }
}

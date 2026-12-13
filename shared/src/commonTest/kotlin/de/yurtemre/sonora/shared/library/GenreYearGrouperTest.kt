package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals

class GenreYearGrouperTest {
    private fun song(id: Long, genre: String? = null, year: Int? = null, art: String? = null) = Song(
        id = id,
        title = "Track $id",
        artist = "Artist",
        album = "Album",
        durationMs = 180_000L,
        filePath = "/music/$id.flac",
        artworkPath = art,
        genre = genre,
        year = year,
    )

    @Test
    fun genres_mergesCaseInsensitivelyAndRespectsSplitRules() {
        val songs = listOf(
            song(1, genre = "Rock; Electronic", art = "a.jpg"),
            song(2, genre = "rock"),
            song(3, genre = "Jazz"),
            song(4, genre = "   "),
        )
        val rules = GenreSplitRules(enabled = true, delimiters = setOf(";"))
        val groups = GenreYearGrouper.genres(songs, rules)
        assertEquals(listOf("Rock", "Electronic", "Jazz"), groups.map { it.name })
        assertEquals(2, groups[0].songs.size)
        assertEquals("a.jpg", groups[0].artworkPath)
    }

    @Test
    fun decades_groupsValidYearsNewestFirst() {
        val songs = listOf(
            song(1, year = 1994),
            song(2, year = 1999),
            song(3, year = 2023),
            song(4, year = 0),
            song(5, year = null),
        )
        val decades = GenreYearGrouper.decades(songs)
        assertEquals(listOf(2020, 1990), decades.map { it.decade })
        assertEquals(listOf(1999, 1994), decades[1].years)
    }
}

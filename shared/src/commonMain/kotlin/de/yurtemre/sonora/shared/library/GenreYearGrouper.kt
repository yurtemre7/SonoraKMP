package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song

data class GenreGroup(
    val name: String,
    val songs: List<Song>,
    val artworkPath: String?,
)

data class DecadeGroup(
    val decade: Int,
    val songs: List<Song>,
    val years: List<Int>,
    val artworkPath: String?,
)

/** Pure grouping helpers for Genre and Decade / Year browsing. */
object GenreYearGrouper {
    private const val MIN_YEAR = 1900
    private const val MAX_YEAR = 2100

    /** Splits a raw genre tag according to [rules], returning trimmed non-blank tokens. */
    fun splitGenres(raw: String?, rules: GenreSplitRules = SplitRules.genre.value): List<String> {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return emptyList()
        if (!rules.enabled || rules.delimiters.isEmpty()) return listOf(trimmed)
        val regex = ArtistSplitRules.delimiterRegex(rules.delimiters) ?: return listOf(trimmed)
        return trimmed.split(regex).map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    }

    /** Groups [songs] by genre (case-insensitive merge, sorted by song count descending then name). */
    fun genres(songs: List<Song>, rules: GenreSplitRules = SplitRules.genre.value): List<GenreGroup> {
        val buckets = LinkedHashMap<String, MutableList<Song>>()
        val displayNames = LinkedHashMap<String, String>()
        for (song in songs) {
            for (g in splitGenres(song.genre, rules)) {
                val key = g.lowercase()
                displayNames.putIfAbsent(key, g)
                buckets.getOrPut(key) { ArrayList() }.add(song)
            }
        }
        return buckets.entries
            .map { (key, list) ->
                GenreGroup(
                    name = displayNames[key] ?: key,
                    songs = list,
                    artworkPath = list.firstNotNullOfOrNull { it.artworkPath },
                )
            }
            .sortedWith(compareByDescending<GenreGroup> { it.songs.size }.thenBy { it.name.lowercase() })
    }

    /** Groups [songs] with valid years into decades (e.g. 1990, 2000, 2020), newest decade first. */
    fun decades(songs: List<Song>): List<DecadeGroup> {
        val buckets = LinkedHashMap<Int, MutableList<Song>>()
        for (song in songs) {
            val y = song.year ?: continue
            if (y !in MIN_YEAR..MAX_YEAR) continue
            val decade = (y / 10) * 10
            buckets.getOrPut(decade) { ArrayList() }.add(song)
        }
        return buckets.entries
            .sortedByDescending { it.key }
            .map { (decade, list) ->
                val sortedSongs = list.sortedWith(compareByDescending<Song> { it.year ?: 0 }.thenBy { it.title.lowercase() })
                val years = sortedSongs.mapNotNull { it.year }.distinct().sortedDescending()
                DecadeGroup(
                    decade = decade,
                    songs = sortedSongs,
                    years = years,
                    artworkPath = sortedSongs.firstNotNullOfOrNull { it.artworkPath },
                )
            }
    }
}

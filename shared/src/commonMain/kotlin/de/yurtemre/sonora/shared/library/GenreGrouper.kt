package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.GenreGroup
import de.yurtemre.sonora.shared.model.Song

/** Genre splitting and grouping. Applied at grouping time, so changing the rules never needs a rescan. */
object GenreGrouper {
    /** Individual genres of a tag: trimmed, deduplicated case-insensitively, empty for a blank tag. */
    fun parse(genre: String?, rules: GenreSplitRules = SplitRules.genre.value): List<String> {
        val trimmed = genre?.trim().orEmpty()
        if (trimmed.isEmpty()) return emptyList()
        val re = if (rules.enabled) ArtistSplitRules.delimiterRegex(rules.delimiters) else null
        val parts = if (re == null) listOf(trimmed) else trimmed.split(re)
        val seen = HashSet<String>()
        return parts.map { it.trim() }.filter { it.isNotEmpty() && seen.add(it.lowercase()) }
    }

    /** One group per genre (lower-case key, first spelling); songs without a genre tag are left out. */
    fun build(songs: List<Song>, rules: GenreSplitRules = SplitRules.genre.value): List<GenreGroup> {
        val names = LinkedHashMap<String, String>()
        val bySong = HashMap<String, MutableList<Song>>()
        for (song in songs) {
            for (g in parse(song.genre, rules)) {
                val lower = g.lowercase()
                names.getOrPut(lower) { g }
                bySong.getOrPut(lower) { ArrayList() }.add(song)
            }
        }
        return names.map { (lower, name) -> GenreGroup(name, bySong.getValue(lower)) }.sortedBy { it.name.lowercase() }
    }
}

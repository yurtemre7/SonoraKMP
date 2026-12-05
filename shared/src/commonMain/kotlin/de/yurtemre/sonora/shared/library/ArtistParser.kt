package de.yurtemre.sonora.shared.library

/**
 * Individual-artist parsing (LIB-09). Departs from Flutter: `/`, `&`, `x`, `+`, `with`, `vs`, `feat`…
 * only split when surrounded by whitespace, so `AC/DC` and `Simon&Garfunkel` stay whole. The delimiters and the
 * never-split exceptions are configurable ([ArtistSplitRules]); the defaults reproduce the original behaviour.
 */
object ArtistParser {
    const val UNKNOWN_ARTIST = Placeholders.UNKNOWN_ARTIST

    fun parse(artist: String, rules: ArtistSplitRules = SplitRules.artist.value): List<String> {
        val trimmed = artist.trim()
        if (Placeholders.isUnknownArtist(trimmed)) return listOf(UNKNOWN_ARTIST)
        val seen = HashSet<String>()
        val result = ArrayList<String>()
        for (raw in rules.split(trimmed)) {
            val part = raw.trim().trimStart('(', '[', ' ').trimEnd(')', ']', ' ').trim()
            if (part.isEmpty()) continue
            if (seen.add(part.lowercase())) result.add(part)
        }
        return result.ifEmpty { listOf(UNKNOWN_ARTIST) }
    }
}

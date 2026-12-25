package de.yurtemre.sonora.shared.library

/**
 * Individual-artist parsing (LIB-09). Departs from Flutter: `/`, `&`, `x`, `+`, `with`, `vs`, `feat`…
 * only split when surrounded by whitespace, so `AC/DC` and `Simon&Garfunkel` stay whole. The delimiters and the
 * never-split exceptions are configurable ([ArtistSplitRules]); the defaults reproduce the original behaviour.
 */
object ArtistParser {
    const val UNKNOWN_ARTIST = Placeholders.UNKNOWN_ARTIST

    fun parse(artist: String, rules: ArtistSplitRules = SplitRules.artist.value): List<String> = parsed(artist, rules).names

    /** [parse] with the lower-case names that grouping compares; remembered by [rules], as the same tags come up all the time. */
    internal fun parsed(artist: String, rules: ArtistSplitRules = SplitRules.artist.value): ParsedArtists =
        rules.remembered(artist) { parseNow(artist, rules) }

    private fun parseNow(artist: String, rules: ArtistSplitRules): ParsedArtists {
        val trimmed = artist.trim()
        if (Placeholders.isUnknownArtist(trimmed)) return UNKNOWN
        val names = LinkedHashMap<String, String>()
        for (raw in rules.split(trimmed)) {
            val part = raw.trim().trimStart('(', '[', ' ').trimEnd(')', ']', ' ').trim()
            if (part.isNotEmpty()) names.getOrPut(part.lowercase()) { part }
        }
        return if (names.isEmpty()) UNKNOWN else ParsedArtists(names.values.toList(), names.keys.toList())
    }

    private val UNKNOWN = ParsedArtists(listOf(UNKNOWN_ARTIST), listOf(UNKNOWN_ARTIST.lowercase()))
}

/** The artists of one tag: [names] as written, [keys] the same in lower case. */
internal class ParsedArtists(val names: List<String>, val keys: List<String>)

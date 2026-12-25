package de.yurtemre.sonora.shared.library

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.concurrent.atomics.AtomicArray
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.atomicArrayOfNulls

/**
 * How a combined artist tag such as `Drake feat. Future; Young Thug` is cut into individual artists.
 *
 * Each delimiter is a literal, matched case-insensitively. Whitespace around the text of a delimiter is part of
 * its meaning: ` feat. ` only splits when whitespace surrounds it, while `;` also splits `A;B`. [exceptions] are
 * whole names (`AC/DC`) that are never cut, wherever they appear in the tag.
 */
@OptIn(ExperimentalAtomicApi::class)
data class ArtistSplitRules(
    val delimiters: Set<String> = DEFAULT_DELIMITERS,
    val exceptions: Set<String> = DEFAULT_EXCEPTIONS,
) {
    private val regex: Regex? by lazy { delimiterRegex(delimiters) }

    private class Remembered(val artist: String, val parsed: ParsedArtists)

    /**
     * One place per hash, so it never grows: of two tags that share a place the later one stays, and the other is parsed
     * again. Any thread may read and write it; at worst two of them parse the same tag.
     */
    private val memory: AtomicArray<Remembered?> by lazy { atomicArrayOfNulls(MEMORY_SIZE) }

    internal fun remembered(artist: String, parse: () -> ParsedArtists): ParsedArtists {
        val place = artist.hashCode().let { it xor (it ushr 16) } and (MEMORY_SIZE - 1)
        memory.loadAt(place)?.let { if (it.artist == artist) return it.parsed }
        return parse().also { memory.storeAt(place, Remembered(artist, it)) }
    }

    /** Splits [text] into parts, keeping [exceptions] whole. Does no trimming, bracket cleanup or dedupe. */
    fun split(text: String): List<String> {
        val re = regex ?: return listOf(text)
        val names = exceptions.map { it.trim() }.filter { it.isNotEmpty() }
        if (names.isEmpty()) return text.split(re)
        val kept = ArrayList<String>()
        val masked = StringBuilder()
        var i = 0
        while (i < text.length) {
            val hit = names
                .filter { text.regionMatches(i, it, 0, it.length, ignoreCase = true) && isWholeWord(text, i, it.length) }
                .maxByOrNull { it.length }
            if (hit != null) {
                masked.append(PLACEHOLDER_START).append(kept.size).append(PLACEHOLDER_END)
                kept += text.substring(i, i + hit.length)
                i += hit.length
            } else {
                masked.append(text[i])
                i++
            }
        }
        return masked.toString().split(re).map { part ->
            var out = part
            kept.forEachIndexed { idx, original -> out = out.replace("$PLACEHOLDER_START$idx$PLACEHOLDER_END", original) }
            out
        }
    }

    companion object {
        /** A power of two; more than the different artist tags of nearly every library. */
        private const val MEMORY_SIZE = 8_192

        private const val PLACEHOLDER_START = ''
        private const val PLACEHOLDER_END = ''

        /** The behaviour before this was configurable: `,` `;` `\` anywhere, the words and symbols only between spaces. */
        val DEFAULT_DELIMITERS: Set<String> = linkedSetOf(
            ",", ";", "\\", " feat. ", " feat ", " ft. ", " ft ", " featuring ", " vs. ", " vs ", " with ", " x ", " + ", " / ", " & ",
        )

        /** None: the defaults keep the original splitting; people add the names they need (`Simon & Garfunkel`). */
        val DEFAULT_EXCEPTIONS: Set<String> = emptySet()

        val Default = ArtistSplitRules()

        /**
         * Delimiter as typed by a person → stored form, or null when blank. A word (`feat.`, `with`) is stored between
         * spaces so it only splits as a separate word; a symbol (`;`, `|`) is stored bare and splits anywhere.
         */
        fun normalizeDelimiter(input: String): String? {
            val core = input.trim()
            if (core.isEmpty()) return null
            val lead = if (core.first().isLetterOrDigit()) " " else ""
            val trail = if (core.last().isLetterOrDigit() || core.last() == '.') " " else ""
            return lead + core + trail
        }

        private fun isWholeWord(text: String, start: Int, length: Int): Boolean {
            val before = text.getOrNull(start - 1)
            val after = text.getOrNull(start + length)
            return (before == null || !before.isLetterOrDigit()) && (after == null || !after.isLetterOrDigit())
        }

        /** One regex for all [delimiters]; a delimiter's own leading or trailing space makes surrounding whitespace mandatory. */
        internal fun delimiterRegex(delimiters: Set<String>): Regex? {
            val parts = delimiters.mapNotNull { raw ->
                val core = raw.trim()
                if (core.isEmpty()) return@mapNotNull null
                val lead = if (raw.first().isWhitespace()) "\\s+" else "\\s*"
                val trail = if (raw.last().isWhitespace()) "\\s+" else "\\s*"
                core.length to "$lead${Regex.escape(core)}$trail"
            }.sortedByDescending { it.first }.map { it.second }
            if (parts.isEmpty()) return null
            return Regex(parts.joinToString("|"), RegexOption.IGNORE_CASE)
        }
    }
}

/** Genre tags are not split unless [enabled]; then every literal in [delimiters] separates genres. */
data class GenreSplitRules(
    val enabled: Boolean = false,
    val delimiters: Set<String> = DEFAULT_DELIMITERS,
) {
    companion object {
        val DEFAULT_DELIMITERS: Set<String> = linkedSetOf(";", "/", ",")

        /** The delimiters the settings page offers. */
        val CHOICES: List<String> = listOf(";", "/", ",")
        val Default = GenreSplitRules()
    }
}

/**
 * The split rules grouping uses by default. The app copies the saved settings in here, so every grouping call (and
 * the flows that regroup when it changes) sees the same rules without each caller threading them through.
 */
object SplitRules {
    private val _artist = MutableStateFlow(ArtistSplitRules.Default)
    private val _genre = MutableStateFlow(GenreSplitRules.Default)
    val artist: StateFlow<ArtistSplitRules> get() = _artist
    val genre: StateFlow<GenreSplitRules> get() = _genre

    fun update(artist: ArtistSplitRules, genre: GenreSplitRules) {
        _artist.value = artist
        _genre.value = genre
    }
}

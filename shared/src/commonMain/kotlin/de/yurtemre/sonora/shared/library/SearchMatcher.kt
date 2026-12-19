package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.ArtistGroup
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song

/**
 * The one search matcher (LIB-13) behind the Home search, the library tabs and every picker, so a query finds the
 * same things everywhere. [LibrarySearchIndex] documents the rules: AND of whitespace terms, each a substring of
 * some field ignoring case, accents, kana type and punctuation, ranked by relevance.
 *
 * [items] are folded once, when the matcher is built (do that off the main thread for a whole library); [search]
 * then only compares. Not thread-safe to build concurrently, but [search] only reads and may be called from any
 * thread once built.
 */
class SearchMatcher<T>(val items: List<T>, target: (T) -> SearchTarget) {
    private val targets: List<SearchTarget> = items.map(target)

    /**
     * Every item for a blank [query]; otherwise the matches, most relevant first, equally relevant ones in the order
     * of [items].
     */
    fun search(query: String): List<T> = search(SearchQuery.parse(query))

    /** As [search], with a query parsed once by [SearchQuery.parse] (null = blank). */
    fun search(query: SearchQuery?): List<T> {
        if (query == null) return items
        val hits = ArrayList<Pair<T, Int>>()
        for (i in items.indices) {
            val score = targets[i].score(query)
            if (score > 0) hits += items[i] to score
        }
        // sortedByDescending is stable, so ties keep the input order.
        return hits.sortedByDescending { it.second }.map { it.first }
    }

    companion object {
        /** Songs as the Home search sees them: title, artist, album, album artist, genre and year. */
        fun songs(songs: List<Song>): SearchMatcher<Song> = SearchMatcher(songs, SearchTarget::song)
        fun albums(albums: List<AlbumGroup>): SearchMatcher<AlbumGroup> = SearchMatcher(albums, SearchTarget::album)
        fun artists(artists: List<ArtistGroup>): SearchMatcher<ArtistGroup> = SearchMatcher(artists, SearchTarget::artist)
        fun playlists(playlists: List<Playlist>): SearchMatcher<Playlist> = SearchMatcher(playlists, SearchTarget::playlist)
    }
}

/**
 * A searchable value: folded text, the same text without punctuation/spaces, which squashed offsets begin a word,
 * and its ranking weight. [wholeWordsOnly] fields (genre) match only as a whole field or at a word start.
 */
class SearchField(raw: String, val weight: Int, val wholeWordsOnly: Boolean = false) {
    internal val text = normalizeForSearch(raw)
    internal val squashed: String
    internal val wordStarts: BooleanArray

    init {
        val sb = StringBuilder(text.length)
        val starts = BooleanArray(text.length + 1)
        var i = 0
        var inWord = false
        while (i < text.length) {
            val cp = codePointAt(text, i)
            val len = if (cp >= 0x10000) 2 else 1
            if (isWordCodePoint(cp)) {
                if (!inWord) starts[sb.length] = true
                sb.append(text, i, i + len)
                inWord = true
            } else {
                inWord = false
            }
            i += len
        }
        squashed = sb.toString()
        wordStarts = starts
    }
}

/** One item's searchable fields, folded once; a four-digit term may also match [year]. */
class SearchTarget(val fields: List<SearchField>, val year: Int? = null) {
    /**
     * 0 = some term matched no field; otherwise the summed best field score of every term, plus a bonus for the best
     * field that equals or starts with the whole (multi-term) query.
     */
    fun score(query: SearchQuery): Int {
        var total = 0
        for (t in query.terms) {
            var best = 0
            for (f in fields) {
                val s = termScore(t, f)
                if (s > best) best = s
            }
            if (best == 0 && year != null && t.text.length == 4 && t.text == year.toString()) best = YEAR_SCORE
            if (best == 0) return 0
            total += best
        }
        val phrase = query.phrase ?: return total
        var bonus = 0
        for (f in fields) {
            val b = when {
                f.text == phrase.text || (phrase.squashed.isNotEmpty() && f.squashed == phrase.squashed) -> PHRASE_EQUAL
                f.text.startsWith(phrase.text) || (phrase.squashed.isNotEmpty() && f.squashed.startsWith(phrase.squashed)) -> PHRASE_PREFIX
                else -> 0
            } * f.weight
            if (b > bonus) bonus = b
        }
        return total + bonus
    }

    fun matches(query: SearchQuery): Boolean = score(query) > 0

    /** [score] for a raw query; 0 for a blank one. */
    fun score(query: String): Int = SearchQuery.parse(query)?.let(::score) ?: 0

    /** True for a blank query, like [SearchMatcher.search]. */
    fun matches(query: String): Boolean = SearchQuery.parse(query)?.let(::matches) ?: true

    companion object {
        private const val PHRASE_EQUAL = 10
        private const val PHRASE_PREFIX = 5
        private const val YEAR_SCORE = 1

        fun song(s: Song): SearchTarget = SearchTarget(
            listOf(
                SearchField(s.title, 3), SearchField(s.artist, 2), SearchField(s.album, 1),
                SearchField(s.albumArtist.orEmpty(), 1), SearchField(s.genre.orEmpty(), 1, wholeWordsOnly = true),
            ),
            s.year,
        )

        fun album(a: AlbumGroup): SearchTarget = SearchTarget(listOf(SearchField(a.name, 2), SearchField(a.artist, 1)))

        fun artist(a: ArtistGroup): SearchTarget = SearchTarget(listOf(SearchField(a.name, 1)))

        fun playlist(p: Playlist): SearchTarget = SearchTarget(listOf(SearchField(p.name, 1)))
    }
}

/** A parsed, folded query: its terms, plus the whole query folded and squashed for the phrase bonus. */
class SearchQuery private constructor(internal val terms: List<SearchTerm>, internal val phrase: SearchTerm?) {
    companion object {
        private val WHITESPACE = Regex("""\s+""")

        /** Null for a blank query. */
        fun parse(query: String): SearchQuery? {
            val folded = normalizeForSearch(query.trim())
            val all = folded.split(WHITESPACE).filter { it.isNotEmpty() }.map { SearchTerm(it, squash(it)) }
            // Punctuation-only terms ("love - story") are dropped unless nothing else is left.
            val terms = all.filter { it.squashed.isNotEmpty() }.ifEmpty { all }
            if (terms.isEmpty()) return null
            val phrase = if (terms.size > 1) {
                val text = terms.joinToString(" ") { it.text }
                SearchTerm(text, squash(text))
            } else null
            return SearchQuery(terms, phrase)
        }
    }
}

internal class SearchTerm(val text: String, val squashed: String) {
    /**
     * Typed punctuation ("ac/dc", "多田・ヒカル") makes the squashed form a deliberate token; long terms rarely
     * cross words by chance, and CJK terms ("랑해", "多田ひ") cross words from two characters on.
     */
    val crossesWords = text != squashed || squashed.length >= SQUASHED_ANYWHERE_MIN ||
        (squashed.length >= 2 && hasCjk(squashed))

    private companion object {
        const val SQUASHED_ANYWHERE_MIN = 4
    }
}

/**
 * Tiers: whole field 9 (also when equal once punctuation is dropped, so "help" finds "Help!" first), field start
 * 6, word start 4, inside a word 2; without punctuation: field start 5, elsewhere 1. The punctuation-free
 * "elsewhere" tier must start at a word unless the term [SearchTerm.crossesWords], so "eh" does not find "The Hives".
 */
private fun termScore(t: SearchTerm, f: SearchField): Int {
    val squashedEqual = t.squashed.isNotEmpty() && f.squashed == t.squashed
    val base = when {
        f.text == t.text || squashedEqual -> 9
        f.text.startsWith(t.text) -> 6
        wordStart(f.text, t.text) -> 4
        f.wholeWordsOnly -> when {
            t.squashed.isEmpty() -> return 0
            f.squashed.startsWith(t.squashed) -> 5
            squashedContains(f, t, atWordStart = true) -> 1
            else -> return 0
        }
        f.text.contains(t.text) -> 2
        t.squashed.isEmpty() -> return 0
        f.squashed.startsWith(t.squashed) -> 5
        squashedContains(f, t) -> 1
        else -> return 0
    }
    return base * f.weight
}

private fun squashedContains(f: SearchField, t: SearchTerm, atWordStart: Boolean = !t.crossesWords): Boolean {
    var i = f.squashed.indexOf(t.squashed)
    if (i < 0) return false
    if (!atWordStart) return true
    while (i >= 0) {
        if (f.wordStarts[i]) return true
        i = f.squashed.indexOf(t.squashed, i + 1)
    }
    return false
}

private fun wordStart(text: String, term: String): Boolean {
    var i = text.indexOf(term)
    while (i >= 0) {
        if (i == 0 || !isWordCodePoint(codePointBefore(text, i))) return true
        i = text.indexOf(term, i + 1)
    }
    return false
}

/** The code point that ends right before [index], joining a surrogate pair into one code point. */
private fun codePointBefore(text: String, index: Int): Int {
    val low = text[index - 1]
    if (low.isLowSurrogate() && index >= 2 && text[index - 2].isHighSurrogate()) {
        return 0x10000 + ((text[index - 2].code - 0xD800) shl 10) + (low.code - 0xDC00)
    }
    return low.code
}

private fun hasCjk(s: String): Boolean {
    var i = 0
    while (i < s.length) {
        val cp = codePointAt(s, i)
        if (isCjkCodePoint(cp)) return true
        i += if (cp >= 0x10000) 2 else 1
    }
    return false
}

/** The code point that starts at [index], joining a surrogate pair into one code point. */
private fun codePointAt(text: String, index: Int): Int {
    val c = text[index]
    if (c.isHighSurrogate() && index + 1 < text.length && text[index + 1].isLowSurrogate()) {
        return 0x10000 + ((c.code - 0xD800) shl 10) + (text[index + 1].code - 0xDC00)
    }
    return c.code
}

/** [s] without punctuation, symbols and spaces; classified per code point so supplementary letters (𠮷) stay. */
private fun squash(s: String): String = buildString(s.length) {
    var i = 0
    while (i < s.length) {
        val c = s[i]
        val pair = c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()
        val cp = if (pair) 0x10000 + ((c.code - 0xD800) shl 10) + (s[i + 1].code - 0xDC00) else c.code
        val len = if (pair) 2 else 1
        if (isWordCodePoint(cp)) append(s, i, i + len)
        i += len
    }
}

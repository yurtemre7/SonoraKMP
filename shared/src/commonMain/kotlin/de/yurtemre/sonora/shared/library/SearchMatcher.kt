package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.ArtistGroup
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * The one search matcher (LIB-13) behind the Home search, the library tabs and every picker, so a query finds the
 * same things everywhere. [LibrarySearchIndex] documents the rules: AND of whitespace terms, each a substring of
 * some field ignoring case, accents, kana type and punctuation, ranked by relevance.
 *
 * [items] are folded once, when the matcher is built (do that off the main thread for a whole library); [search]
 * then only compares. Immutable once built: [search] only reads and may be called from any thread.
 */
class SearchMatcher<T> private constructor(val items: List<T>, private val targets: List<SearchTarget>) {
    constructor(items: List<T>, target: (T) -> SearchTarget) : this(items, items.map(target))

    /**
     * Every item for a blank [query]; otherwise the matches, most relevant first, equally relevant ones in the order
     * of [items].
     */
    fun search(query: String): List<T> = search(SearchQuery.parse(query))

    /**
     * As [search], with a query parsed once by [SearchQuery.parse] (null = blank). [ensureActive] is called every
     * few hundred items so a superseded search can stop early (pass the coroutine's `ensureActive`).
     */
    fun search(query: SearchQuery?, ensureActive: () -> Unit = {}): List<T> {
        if (query == null) return items
        val n = items.size
        val hits = IntArray(n)
        val scores = IntArray(n)
        var count = 0
        var max = 0
        for (i in 0 until n) {
            if (i and CANCEL_CHECK_MASK == 0) ensureActive()
            val score = targets[i].score(query)
            if (score > 0) {
                hits[count] = i; scores[count] = score; count++
                if (score > max) max = score
            }
        }
        return rankByScore(count, scores, max) { items[hits[it]] }
    }

    /** As [search], stopping with a CancellationException as soon as the calling coroutine is cancelled. */
    suspend fun searchCancellable(query: String): List<T> {
        val ctx = currentCoroutineContext()
        return search(SearchQuery.parse(query)) { ctx.ensureActive() }
    }

    companion object {
        /** Songs as the Home search sees them: title, artist, album, album artist, genre and year. */
        fun songs(songs: List<Song>): SearchMatcher<Song> = SearchMatcher(songs, SearchTarget::song)
        fun albums(albums: List<AlbumGroup>): SearchMatcher<AlbumGroup> = SearchMatcher(albums, SearchTarget::album)
        fun artists(artists: List<ArtistGroup>): SearchMatcher<ArtistGroup> = SearchMatcher(artists, SearchTarget::artist)
        fun playlists(playlists: List<Playlist>): SearchMatcher<Playlist> = SearchMatcher(playlists, SearchTarget::playlist)

        internal fun <T> of(items: List<T>, targets: List<SearchTarget>): SearchMatcher<T> = SearchMatcher(items, targets)
    }
}

/**
 * Builds [SearchMatcher]s for lists that are rebuilt often (album and artist groups after every library change)
 * and reuses the folded target of every item whose [key] was seen in the previous build, so only new or changed
 * items are folded. [key] must cover everything [fold] reads. Not thread-safe: build from one coroutine at a time.
 */
class SearchTargetCache<T>(private val key: (T) -> Any, private val fold: (T) -> SearchTarget) {
    private var previous = HashMap<Any, SearchTarget>()

    fun matcher(items: List<T>, ensureActive: () -> Unit = {}): SearchMatcher<T> {
        val next = HashMap<Any, SearchTarget>(items.size * 2)
        val targets = ArrayList<SearchTarget>(items.size)
        for ((i, item) in items.withIndex()) {
            if (i and CANCEL_CHECK_MASK == 0) ensureActive()
            val k = key(item)
            val t = next[k] ?: previous[k] ?: fold(item)
            next[k] = t
            targets += t
        }
        previous = next
        return SearchMatcher.of(items, targets)
    }

    companion object {
        /** Albums keyed by the exact name and artist text the album target folds. */
        fun albums(): SearchTargetCache<AlbumGroup> = SearchTargetCache({ it.name to it.artist }, SearchTarget::album)
        fun artists(): SearchTargetCache<ArtistGroup> = SearchTargetCache({ it.name }, SearchTarget::artist)
    }
}

/** Search loops check for cancellation once every this many + 1 items. */
internal const val CANCEL_CHECK_MASK = 511

/** Above this score (an absurdly long query) [rankByScore] sorts instead of bucketing. */
private const val MAX_BUCKET_SCORE = 4096

/**
 * The [count] hits ordered by descending [scores], equal scores keeping their hit order (a stable counting sort, no
 * comparisons, no boxing); [item] maps a hit number to its item.
 */
internal inline fun <T> rankByScore(count: Int, scores: IntArray, maxScore: Int, item: (Int) -> T): List<T> {
    if (count == 0) return emptyList()
    val out = arrayOfNulls<Any?>(count)
    if (maxScore > MAX_BUCKET_SCORE) {
        val order = (0 until count).sortedByDescending { scores[it] }
        for (i in 0 until count) out[i] = item(order[i])
    } else {
        // Bucket b holds score maxScore - b, so higher scores come first; starts[b] is the next free slot of bucket b.
        val starts = IntArray(maxScore + 2)
        for (i in 0 until count) starts[maxScore - scores[i] + 1]++
        for (b in 1 until starts.size) starts[b] += starts[b - 1]
        for (i in 0 until count) out[starts[maxScore - scores[i]]++] = item(i)
    }
    @Suppress("UNCHECKED_CAST")
    return out.asList() as List<T>
}

/**
 * A searchable value: folded text, the same text without punctuation/spaces, which squashed offsets begin a word,
 * and its ranking weight. [wholeWordsOnly] fields (genre) match only as a whole field or at a word start.
 */
internal class SearchField(raw: String, val weight: Int, val wholeWordsOnly: Boolean = false) {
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

/**
 * One item's searchable fields, folded once; a four-digit term may also match [year]. Built by the factories in the
 * companion ([song], [album], …).
 */
class SearchTarget internal constructor(internal val fields: List<SearchField>, val year: Int? = null) {
    /**
     * 0 = some term matched no field; otherwise the summed best field score of every term, plus a bonus for the best
     * field that equals or starts with the whole (multi-term) query.
     */
    fun score(query: SearchQuery): Int {
        // Index loops: this runs per item per keystroke, and list iterators would allocate.
        val terms = query.terms
        var total = 0
        for (ti in terms.indices) {
            val t = terms[ti]
            var best = 0
            for (fi in fields.indices) {
                val s = termScore(t, fields[fi])
                if (s > best) best = s
            }
            if (best == 0 && year != null && t.text.length == 4 && t.text == year.toString()) best = YEAR_SCORE
            if (best == 0) return 0
            total += best
        }
        val phrase = query.phrase ?: return total
        var bonus = 0
        for (fi in fields.indices) {
            val f = fields[fi]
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

        /** A setting: its [title], the [page] it is on and its [description]. */
        fun setting(title: String, page: String, description: String): SearchTarget =
            SearchTarget(listOf(SearchField(title, 3), SearchField(page, 1), SearchField(description, 1)))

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

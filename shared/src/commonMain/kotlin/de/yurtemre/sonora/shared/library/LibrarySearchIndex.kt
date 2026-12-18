package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.AlbumSort
import de.yurtemre.sonora.shared.model.ArtistGroup
import de.yurtemre.sonora.shared.model.ArtistSort
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongSort

/**
 * Library search (LIB-13, audit/data §6). AND of whitespace terms; each term matches as a substring of a field,
 * ignoring case, accents, kana type and punctuation ("acdc" finds "AC/DC"). Songs search title, artist, album,
 * album artist and genre (genre only as a whole word), and a four-digit term also matches the year. With a query,
 * results are ranked by relevance (whole field > field start > word start > inside a word, title > artist > album),
 * a field that equals or starts with the whole query ranks first, and the chosen sort only orders equally relevant
 * results. Not thread-safe.
 */
class LibrarySearchIndex(songs: List<Song> = emptyList()) {
    private var songs: List<Song> = songs
    private val sortedCache = HashMap<String, List<Song>>()
    private val folded = HashMap<Long, List<Field>>()

    fun build(songs: List<Song>) {
        this.songs = songs
        sortedCache.clear()
        folded.clear()
    }

    fun getSortedSongs(sort: SongSort, ascending: Boolean): List<Song> =
        sortedCache.getOrPut("${sort.storageName}_$ascending") { LibrarySorter.sortSongs(songs, sort, ascending) }

    /**
     * [order] replaces the plain sort for ordering the matches before the (stable) relevance ranking, for sorts that
     * need outside data such as play counts; it only decides between equally relevant songs.
     */
    fun searchSongs(
        query: String,
        sort: SongSort = SongSort.Title,
        ascending: Boolean = true,
        order: ((List<Song>) -> List<Song>)? = null,
    ): List<Song> {
        val q = parse(query) ?: return getSortedSongs(sort, ascending)
        val scored = HashMap<Long, Int>()
        val matches = songs.filter { s ->
            val fields = folded.getOrPut(s.id) {
                listOf(
                    Field(s.title, 3), Field(s.artist, 2), Field(s.album, 1),
                    Field(s.albumArtist.orEmpty(), 1), Field(s.genre.orEmpty(), 1, wholeWordsOnly = true),
                )
            }
            val score = score(q, fields, s.year)
            if (score > 0) scored[s.id] = score
            score > 0
        }
        return (order?.invoke(matches) ?: LibrarySorter.sortSongs(matches, sort, ascending)).sortedByDescending { scored[it.id] ?: 0 }
    }

    fun searchAlbums(albums: List<AlbumGroup>, query: String, sort: AlbumSort = AlbumSort.Name, ascending: Boolean = true): List<AlbumGroup> {
        val q = parse(query) ?: return LibrarySorter.sortAlbums(albums, sort, ascending)
        // Matches keep the input order (not a hash map's key order), so equal results never shuffle between calls.
        val scores = HashMap<AlbumGroup, Int>()
        val matches = albums.filter { a ->
            val sc = score(q, listOf(Field(a.name, 2), Field(a.artist, 1)))
            if (sc > 0) scores[a] = sc
            sc > 0
        }
        return LibrarySorter.sortAlbums(matches, sort, ascending).sortedByDescending { scores[it] ?: 0 }
    }

    fun searchArtists(artists: List<ArtistGroup>, query: String, sort: ArtistSort = ArtistSort.Name, ascending: Boolean = true): List<ArtistGroup> {
        val q = parse(query) ?: return LibrarySorter.sortArtists(artists, sort, ascending)
        val scores = HashMap<ArtistGroup, Int>()
        val matches = artists.filter { a ->
            val sc = score(q, listOf(Field(a.name, 1)))
            if (sc > 0) scores[a] = sc
            sc > 0
        }
        return LibrarySorter.sortArtists(matches, sort, ascending).sortedByDescending { scores[it] ?: 0 }
    }

    /**
     * A searchable value: folded text, the same text without punctuation/spaces, which squashed offsets begin a
     * word, and its ranking weight. [wholeWordsOnly] fields (genre) match only as a whole field or at a word start.
     */
    private class Field(raw: String, val weight: Int, val wholeWordsOnly: Boolean = false) {
        val text = normalizeForSearch(raw)
        val squashed: String
        val wordStarts: BooleanArray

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

    private class Term(val text: String, val squashed: String) {
        /**
         * Typed punctuation ("ac/dc", "多田・ヒカル") makes the squashed form a deliberate token; long terms rarely
         * cross words by chance, and CJK terms ("랑해", "多田ひ") cross words from two characters on.
         */
        val crossesWords = text != squashed || squashed.length >= SQUASHED_ANYWHERE_MIN ||
            (squashed.length >= 2 && hasCjk(squashed))
    }

    /** The parsed query: its terms, plus the whole query folded and squashed for the phrase bonus. */
    private class Query(val terms: List<Term>, val phrase: Term?)

    /** Null for a blank query. */
    private fun parse(query: String): Query? {
        val folded = normalizeForSearch(query.trim())
        val all = folded.split(WHITESPACE).filter { it.isNotEmpty() }.map { Term(it, squash(it)) }
        // Punctuation-only terms ("love - story") are dropped unless nothing else is left.
        val terms = all.filter { it.squashed.isNotEmpty() }.ifEmpty { all }
        if (terms.isEmpty()) return null
        val phrase = if (terms.size > 1) {
            val text = terms.joinToString(" ") { it.text }
            Term(text, squash(text))
        } else null
        return Query(terms, phrase)
    }

    /**
     * 0 = some term matched no field; otherwise the summed best field score of every term, plus a bonus for the best
     * field that equals or starts with the whole (multi-term) query. A four-digit term may match [year] instead.
     */
    private fun score(q: Query, fields: List<Field>, year: Int? = null): Int {
        var total = 0
        for (t in q.terms) {
            var best = 0
            for (f in fields) {
                val s = termScore(t, f)
                if (s > best) best = s
            }
            if (best == 0 && year != null && t.text.length == 4 && t.text == year.toString()) best = YEAR_SCORE
            if (best == 0) return 0
            total += best
        }
        val phrase = q.phrase ?: return total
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

    /**
     * Tiers: whole field 9 (also when equal once punctuation is dropped, so "help" finds "Help!" first), field start
     * 6, word start 4, inside a word 2; without punctuation: field start 5, elsewhere 1. The punctuation-free
     * "elsewhere" tier must start at a word unless the term [Term.crossesWords], so "eh" does not find "The Hives".
     */
    private fun termScore(t: Term, f: Field): Int {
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

    private fun squashedContains(f: Field, t: Term, atWordStart: Boolean = !t.crossesWords): Boolean {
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

    companion object {
        private val WHITESPACE = Regex("""\s+""")
        private const val SQUASHED_ANYWHERE_MIN = 4
        private const val PHRASE_EQUAL = 10
        private const val PHRASE_PREFIX = 5
        private const val YEAR_SCORE = 1

        fun filterPlaylists(playlists: List<Playlist>, query: String): List<Playlist> {
            val q = normalizeForSearch(query.trim())
            return if (q.isEmpty()) playlists else playlists.filter { normalizeForSearch(it.name).contains(q) }
        }
    }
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

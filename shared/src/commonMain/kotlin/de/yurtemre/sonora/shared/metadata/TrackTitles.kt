package de.yurtemre.sonora.shared.metadata

import de.yurtemre.sonora.shared.library.isCjkCodePoint
import de.yurtemre.sonora.shared.library.normalizeForSearch

/**
 * Compares song titles from files with a MusicBrainz track list (D-135), to tell another record from the same record
 * tagged loosely. Forgiving on purpose: letter case, diacritics, punctuation, additions in brackets, an artist or track
 * number from the file name and small typos still agree. What cannot be compared (a missing or placeholder title, or a
 * title written in another script) is [Verdict.Unknown], never a difference.
 */
internal object TrackTitles {
    enum class Verdict { Agree, Differ, Unknown }

    /** What the titles of [local] say about a release. */
    class Evidence(
        /** Local titles found in the release, each release track counted once, wherever it stands. */
        val found: Int,
        /** Local titles that are not in the release. */
        val missing: Int,
        /** Per position, only when both lists have the same length; else empty. */
        val positions: List<Verdict>,
        /** A local title belongs to another position of the release. */
        val moved: Boolean,
    ) {
        /** At least half of the titles that say anything are not in the release: another record. */
        val otherRecord: Boolean get() = missing > 0 && missing >= found
    }

    /** [local] in album order against [remote] in release order. */
    fun evidence(local: List<LocalTrack>, remote: List<MbTrack>): Evidence {
        val l = local.mapIndexed { i, t -> Title(t.title, placeholder = isPlaceholder(t.title, t.track, i + 1)) }
        val r = remote.map { Title(it.title, placeholder = isUntitled(it.title)) }
        val verdicts = l.map { a -> r.map { b -> compare(a, b) } }
        val aligned = l.size == r.size
        val positions = if (aligned) l.indices.map { verdicts[it][it] } else emptyList()

        val used = BooleanArray(r.size)
        val isFound = BooleanArray(l.size)
        fun claim(i: Int, j: Int) { used[j] = true; isFound[i] = true }
        // The same position first, then equal titles, then similar ones, so a similar title can't take an equal one's place.
        if (aligned) l.indices.forEach { if (positions[it] == Verdict.Agree) claim(it, it) }
        l.indices.forEach { i ->
            if (!isFound[i]) r.indices.firstOrNull { !used[it] && l[i].sameAs(r[it]) }?.let { claim(i, it) }
        }
        l.indices.forEach { i ->
            if (!isFound[i]) r.indices.firstOrNull { !used[it] && verdicts[i][it] == Verdict.Agree }?.let { claim(i, it) }
        }
        val missing = l.indices.count { i ->
            !isFound[i] && if (aligned) positions[i] == Verdict.Differ else verdicts[i].none { it == Verdict.Unknown }
        }
        val moved = aligned && l.indices.any { i ->
            !l[i].sameAs(r[i]) && r.indices.any { j ->
                j != i && !l[j].sameAs(r[j]) &&
                    (l[i].sameAs(r[j]) || (positions[i] != Verdict.Agree && positions[j] != Verdict.Agree && verdicts[i][j] == Verdict.Agree))
            }
        }
        return Evidence(isFound.count { it }, missing, positions, moved)
    }

    /** Two titles on their own; [evidence] also knows the track number a placeholder repeats. */
    fun compare(local: String, remote: String): Verdict =
        compare(Title(local, isPlaceholder(local, null, null)), Title(remote, isUntitled(remote)))

    private fun compare(a: Title, b: Title): Verdict = when {
        a.sameAs(b) -> Verdict.Agree
        a.placeholder || b.placeholder -> Verdict.Unknown
        a.forms.any { x -> b.forms.any { y -> similar(x, y) } } -> Verdict.Agree
        a.scripts.isNotEmpty() && b.scripts.isNotEmpty() && a.scripts.none { it in b.scripts } -> Verdict.Unknown
        else -> Verdict.Differ
    }

    private class Title(raw: String, val placeholder: Boolean) {
        private val folded = normalizeForSearch(raw.trim())
        private val full = words(folded)

        /** The title, and the title without additions in brackets, a leading track number or a guest. */
        val forms: List<String> = listOf(
            full,
            words(folded.replace(BRACKETS, " ")),
            words(folded.replace(BRACKETS, " ").replace(LEADING_NUMBER, "").replace(GUEST, "")),
        ).filter { it.isNotEmpty() }.distinct()
        val scripts: Set<Int> = full.mapNotNullTo(HashSet(), ::script)

        /** The same text; a title made of symbols only ("???") is compared as it is. */
        fun sameAs(o: Title): Boolean =
            if (full.isEmpty() || o.full.isEmpty()) folded.isNotEmpty() && folded == o.folded else squash(full) == squash(o.full)
    }

    private fun similar(x: String, y: String): Boolean {
        val a = squash(x)
        val b = squash(y)
        if (a == b) return true
        if (contains(x, y) || contains(y, x)) return true
        if (numbers(x) != numbers(y)) return false // "Part 1" and "Part 2" are different songs
        val longest = maxOf(a.length, b.length)
        val shortest = minOf(a.length, b.length)
        val enough = if (a.any(::isCjk) || b.any(::isCjk)) MIN_FUZZY_CJK else MIN_FUZZY
        if (shortest >= enough && 1.0 - distance(a, b).toDouble() / longest >= MIN_LIKENESS) return true
        val wa = x.split(' ').toSet()
        val wb = y.split(' ').toSet()
        val shared = wa.intersect(wb).size
        return shared >= 3 && shared.toDouble() / wa.union(wb).size >= MIN_SHARED_WORDS
    }

    /** [part] stands in [whole] as whole words, or, in scripts without spaces, as two or more characters. */
    private fun contains(whole: String, part: String): Boolean {
        val cjk = part.any(::isCjk)
        if (!cjk && (part.length < 3 || part.none { it.isLetter() })) return false
        return " $part " in " $whole " || (cjk && squash(part).length >= 2 && squash(part) in squash(whole))
    }

    private fun words(s: String): String =
        s.replace("'", "").map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").trim().replace(SPACES, " ")

    private fun squash(s: String): String = s.replace(" ", "")

    private fun isCjk(c: Char): Boolean = isCjkCodePoint(c.code)

    /** Arabic and Roman numerals in a normalised title, in order. */
    private fun numbers(s: String): List<String> = NUMBER.findAll(s).map { it.value }.toList()

    /** A rough script id for a letter: Latin, kana, Han, Hangul, else its Unicode block; null for a digit or space. */
    private fun script(c: Char): Int? = when {
        !c.isLetter() -> null
        c.code < 0x250 || c.code in 0x1E00..0x1EFF -> 0
        c.code in 0x3040..0x30FF -> 1
        c.code in 0x3400..0x9FFF || c.code in 0xF900..0xFAFF || c.code in 0x3005..0x3007 -> 2
        c.code in 0xAC00..0xD7FF || c.code in 0x1100..0x11FF -> 3
        c.code in 0x400..0x52F -> 4
        else -> 0x100 + (c.code shr 8)
    }

    /**
     * True for a title that names no song: blank, "Track 01", "トラック1", "Parça 3", "Unknown", a recorder's file name,
     * or just the song's own [track] number or [position].
     */
    private fun isPlaceholder(title: String, track: Int?, position: Int?): Boolean {
        val text = words(normalizeForSearch(title.trim()))
        if (text.isEmpty()) return title.isBlank()
        val digits = text.filter { it.isDigit() }
        val rest = text.map { if (it.isDigit()) ' ' else it }.joinToString("").split(' ').filter { it.isNotEmpty() }
        if (rest.isEmpty()) {
            val last = text.substringAfterLast(' ').toIntOrNull()
            return digits.length >= 5 || (last != null && (last == track || last == position))
        }
        return rest.all { it in GENERIC || it in UNTITLED } && (digits.isNotEmpty() || rest.any { it in UNTITLED })
    }

    /** MusicBrainz writes "[untitled]", "[silence]" or "[data track]" for a track without a title. */
    private fun isUntitled(title: String): Boolean = title.trim().let { it.startsWith('[') && it.endsWith(']') }

    /** Levenshtein distance. */
    private fun distance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            prev = cur
        }
        return prev[b.length]
    }

    private const val MIN_FUZZY = 4
    private const val MIN_FUZZY_CJK = 6
    private const val MIN_LIKENESS = 0.75
    private const val MIN_SHARED_WORDS = 0.6

    private val SPACES = Regex(" +")
    private val BRACKETS = Regex("""\([^)]*\)|\[[^\]]*]|【[^】]*】|「[^」]*」""")
    private val LEADING_NUMBER = Regex("""^\d{1,3}[\s._-]+""")
    private val GUEST = Regex("""\s(feat|ft|featuring)[.\s].*$""")
    private val NUMBER = Regex("""\d+|\b[ivx]+\b""")

    private fun folded(vararg words: String): Set<String> = words.mapTo(HashSet()) { normalizeForSearch(it) }

    /** Words that name no song next to a number, in the app's languages and as ripping and recording tools write them. */
    private val GENERIC = folded(
        "track", "audiotrack", "audio", "aud", "song", "title", "titel", "file", "recording", "rec", "voice", "wa", "new",
        "cd", "disc", "disk", "side", "no", "artist",
        "parça", "şarkı", "kayıt", "ses", "iz", "disk",
        "トラック", "オーディオ", "ディスク", "録音", "曲", "第", "曲目", "番",
    )

    /** Words that say the title is missing, with or without a number. */
    private val UNTITLED = folded(
        "unknown", "untitled", "unbekannt", "isimsiz", "adsız", "bilinmeyen", "無題", "不明",
    )
}

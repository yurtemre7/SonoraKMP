package de.yurtemre.sonora.shared.library

/**
 * NFKC + lowercase + [foldLetters] + strip combining marks (keeping kana voicing marks) + katakana→hiragana
 * (departs from Flutter's plain lowercase).
 */
expect fun normalizeForSearch(s: String): String

/**
 * Folds lower-case letters that have no Unicode decomposition to their usual Latin spelling, so a plain keyboard
 * finds them: Turkish dotless ı → i, ß → ss, final ς → σ, ł → l, ø → o, đ/ð → d, æ → ae, œ → oe, þ → th, and the
 * typographic apostrophes ’ ʼ → '. Runs after lowercasing and mark stripping (ẞ has already become ß, Ǿ became ø).
 */
internal fun foldLetters(s: String): String {
    if (s.none { it in FOLDS }) return s
    return buildString(s.length + 4) {
        for (c in s) append(FOLDS[c] ?: c)
    }
}

private val FOLDS: Map<Char, String> = mapOf(
    '\u0131' to "i", 'ß' to "ss", 'ς' to "σ", 'ł' to "l", 'ø' to "o", 'đ' to "d",
    'æ' to "ae", 'œ' to "oe", 'þ' to "th", 'ð' to "d", '\u2019' to "'", '\u02BC' to "'",
)

/**
 * Chinese, Japanese and Korean script (Han, kana, Hangul), written without spaces between words, so a squashed
 * match may cross the punctuation or spaces in a field from two characters on.
 */
internal fun isCjkCodePoint(cp: Int): Boolean =
    cp in 0x1100..0x11FF || cp in 0x3040..0x30FF || cp in 0x3130..0x318F || cp in 0x3400..0x4DBF ||
        cp in 0x4E00..0x9FFF || cp in 0xA960..0xA97F || cp in 0xAC00..0xD7FF || cp in 0xF900..0xFAFF ||
        cp in 0xFF66..0xFF9F || cp in 0x20000..0x3FFFF

/** Shared tail of [normalizeForSearch] after Unicode normalization. */
internal fun foldKana(s: String): String = buildString(s.length) {
    for (c in s) append(if (c in '\u30A1'..'\u30F6') c - 0x60 else c)
}

/**
 * True for letters, digits and combining marks (any plane); punctuation, symbols such as emoji, and spaces are
 * separators.
 */
internal expect fun isWordCodePoint(codePoint: Int): Boolean

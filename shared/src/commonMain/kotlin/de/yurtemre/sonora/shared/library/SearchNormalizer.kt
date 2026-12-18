package de.yurtemre.sonora.shared.library

/**
 * NFKC + lowercase + [foldLetters] + strip combining marks (keeping kana voicing marks) + katakana→hiragana
 * (departs from Flutter's plain lowercase).
 */
expect fun normalizeForSearch(s: String): String

/**
 * Folds lower-case letters that have no Unicode decomposition to their usual Latin spelling, so a plain keyboard
 * finds them: Turkish dotless ı → i, ß → ss, final ς → σ, ł → l, ø → o, đ/ð → d, æ → ae, œ → oe, þ → th, and the
 * typographic apostrophes ’ ʼ → '. Runs after lowercasing (ẞ lowercases to ß).
 */
internal fun foldLetters(s: String): String {
    if (s.none { it in FOLDS }) return s
    return buildString(s.length + 4) {
        for (c in s) append(FOLDS[c] ?: c)
    }
}

private val FOLDS: Map<Char, String> = mapOf(
    '\u0131' to "i", 'ß' to "ss", 'ẞ' to "ss", 'ς' to "σ", 'ł' to "l", 'ø' to "o", 'đ' to "d",
    'æ' to "ae", 'œ' to "oe", 'þ' to "th", 'ð' to "d", '\u2019' to "'", '\u02BC' to "'",
)

/** Shared tail of [normalizeForSearch] after Unicode normalization. */
internal fun foldKana(s: String): String = buildString(s.length) {
    for (c in s) append(if (c in '\u30A1'..'\u30F6') c - 0x60 else c)
}

/**
 * True for letters, digits and combining marks (any plane); punctuation, symbols such as emoji, and spaces are
 * separators.
 */
internal expect fun isWordCodePoint(codePoint: Int): Boolean

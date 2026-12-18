package de.yurtemre.sonora.shared.library

import java.text.Normalizer

/** Non-spacing marks except the kana voicing marks (U+3099/U+309A), so NFC puts パ and バ back together. */
private val COMBINING = Regex("""[\p{Mn}&&[^\u3099\u309A]]+""")

actual fun normalizeForSearch(s: String): String {
    // Pure ASCII needs none of the Unicode passes (NFKC/NFD/NFC are identities on it, and no folds apply).
    if (s.all { it.code < 0x80 }) return s.lowercase()
    val nfkc = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase()
    val stripped = Normalizer.normalize(nfkc, Normalizer.Form.NFD).replace(COMBINING, "")
    // Fold after the strip, so a precomposed letter on a folded base (Ǿ → ø + ◌́, ǽ → æ + ◌́) folds too.
    return foldKana(foldLetters(Normalizer.normalize(stripped, Normalizer.Form.NFC)))
}

/** Letters plus combining marks (Mn/Mc), so Indic vowel signs and viramas do not split a word. */
internal actual fun isWordCodePoint(codePoint: Int): Boolean = when (Character.getType(codePoint).toByte()) {
    Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK -> true
    else -> Character.isLetterOrDigit(codePoint)
}

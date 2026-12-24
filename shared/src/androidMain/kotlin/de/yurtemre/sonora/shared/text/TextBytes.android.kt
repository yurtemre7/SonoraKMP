package de.yurtemre.sonora.shared.text

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.Normalizer

actual fun decodeText(bytes: ByteArray): String {
    if (bytes.startsWith(0xEF, 0xBB, 0xBF)) return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
    if (bytes.startsWith(0xFF, 0xFE)) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
    if (bytes.startsWith(0xFE, 0xFF)) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
    val utf8 = bytes.decodeToString()
    if (isMostlyUtf8(utf8)) return utf8
    strict(bytes, "Shift_JIS")?.takeIf(::looksJapanese)?.let { return it }
    return strict(bytes, if (looksTurkish(bytes)) "windows-1254" else "windows-1252") ?: String(bytes, Charsets.ISO_8859_1)
}

internal actual fun composed(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC)

private fun ByteArray.startsWith(vararg mark: Int) = size >= mark.size && mark.indices.all { this[it] == mark[it].toByte() }

/** Valid, or a UTF-8 file with a damaged spot: text in another encoding hardly ever forms valid UTF-8 characters. */
private fun isMostlyUtf8(decoded: String): Boolean {
    val damaged = decoded.count { it == '\uFFFD' }
    return damaged == 0 || decoded.count { it.code > 0x7F && it != '\uFFFD' } > damaged
}

private fun strict(bytes: ByteArray, charset: String): String? = try {
    Charset.forName(charset).newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes)).toString()
} catch (_: CharacterCodingException) {
    null
}

/**
 * Many short Western and Turkish texts are valid Shift-JIS too: `İ` is a half-width kana there, `ér` one kanji. Real
 * Japanese has full-width kana, two kanji in a row or a run of half-width kana.
 */
private fun looksJapanese(s: String): Boolean = JAPANESE.containsMatchIn(s)

private val JAPANESE = Regex("[\u3041-\u30FF]|[\u4E00-\u9FFF]{2}|[\uFF66-\uFF9F]{3}")

/**
 * windows-1254 is windows-1252 with six letters swapped: ğ, ı, ş (and capitals) stand where Icelandic has ð, ý, þ. Of
 * the Western languages only Icelandic and Faroese use those, along with vowels that Turkish does not have.
 */
private fun looksTurkish(bytes: ByteArray): Boolean {
    val used = bytes.mapTo(HashSet()) { it.toInt() and 0xFF }
    return used.any { it in TURKISH } && used.none { it in ICELANDIC }
}

private val TURKISH = setOf(0xD0, 0xDD, 0xDE, 0xF0, 0xFD, 0xFE)

/** á, é, í, ó, ú, æ and their capitals. */
private val ICELANDIC = setOf(0xC1, 0xC9, 0xCD, 0xD3, 0xDA, 0xC6, 0xE1, 0xE9, 0xED, 0xF3, 0xFA, 0xE6)

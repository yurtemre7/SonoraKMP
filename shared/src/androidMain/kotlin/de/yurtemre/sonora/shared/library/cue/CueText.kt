package de.yurtemre.sonora.shared.library.cue

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Decodes raw `.cue` bytes: UTF-8 (BOM or not), then Shift-JIS, then windows-1252, by strict validity. */
object CueText {
    fun decode(bytes: ByteArray): String {
        val hasBom = bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        strict(bytes, if (hasBom) 3 else 0, Charsets.UTF_8)?.let { return it }
        for (name in listOf("Shift_JIS", "windows-1252")) {
            val cs = runCatching { Charset.forName(name) }.getOrNull() ?: continue
            strict(bytes, 0, cs)?.let { return it }
        }
        return String(bytes, Charsets.ISO_8859_1)
    }

    private fun strict(bytes: ByteArray, offset: Int, cs: Charset): String? = try {
        val s = cs.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset)).toString()
        if ('�' in s) null else s
    } catch (_: CharacterCodingException) {
        null
    }
}

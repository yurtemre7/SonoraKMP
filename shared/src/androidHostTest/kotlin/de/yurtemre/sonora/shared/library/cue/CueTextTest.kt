package de.yurtemre.sonora.shared.library.cue

import kotlin.test.*

class CueTextTest {
    private val jp = "TITLE \"夜に駆ける\"\nPERFORMER \"YOASOBI\"\n"

    @Test fun utf8() = assertEquals(jp, CueText.decode(jp.toByteArray(Charsets.UTF_8)))

    @Test fun utf8WithBom() {
        val b = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + jp.toByteArray(Charsets.UTF_8)
        assertEquals(jp, CueText.decode(b))
    }

    @Test fun shiftJis() {
        assertEquals(jp, CueText.decode(jp.toByteArray(charset("Shift_JIS"))))
        val src = "FILE \"a.wav\" WAVE\nTRACK 01 AUDIO\nTITLE \"夜に駆ける\"\nINDEX 01 00:00:00\n"
        val s = CueParser.parse(CueText.decode(src.toByteArray(charset("Shift_JIS"))))
        assertEquals("夜に駆ける", s.files.single().tracks.single().title)
    }

    @Test fun windows1252() {
        val text = "TITLE \"Café Müller – “x”\"\n"
        assertEquals(text, CueText.decode(text.toByteArray(charset("windows-1252"))))
    }

    @Test fun invalidBytesNeverThrow() {
        val s = CueText.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x81.toByte(), 0x00, 0x41))
        assertTrue(s.isNotEmpty())
        assertEquals("", CueText.decode(ByteArray(0)))
    }
}

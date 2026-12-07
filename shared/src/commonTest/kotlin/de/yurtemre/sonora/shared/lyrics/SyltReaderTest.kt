package de.yurtemre.sonora.shared.lyrics

import de.yurtemre.sonora.shared.library.chapters.ArrayByteSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyltReaderTest {
    private fun be32(v: Long) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
    private fun syncsafe(v: Int) = byteArrayOf(((v shr 21) and 0x7F).toByte(), ((v shr 14) and 0x7F).toByte(), ((v shr 7) and 0x7F).toByte(), (v and 0x7F).toByte())
    private fun ascii(s: String) = s.encodeToByteArray()

    private fun frame(id: String, body: ByteArray, v4: Boolean, f2: Int = 0): ByteArray =
        ascii(id) + (if (v4) syncsafe(body.size) else be32(body.size.toLong())) + byteArrayOf(0, f2.toByte()) + body

    private fun utf16(s: String, bom: Boolean = true, bigEndian: Boolean = false): ByteArray {
        val head = if (!bom) ByteArray(0) else if (bigEndian) byteArrayOf(0xFE.toByte(), 0xFF.toByte()) else byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        val body = s.flatMap { if (bigEndian) listOf((it.code shr 8).toByte(), it.code.toByte()) else listOf(it.code.toByte(), (it.code shr 8).toByte()) }
        return head + body.toByteArray() + byteArrayOf(0, 0)
    }

    private fun text(s: String, enc: Int, bom: Boolean = true): ByteArray = when (enc) {
        0 -> s.map { it.code.toByte() }.toByteArray() + byteArrayOf(0)
        1 -> utf16(s, bom)
        2 -> utf16(s, bom = false, bigEndian = true)
        else -> s.encodeToByteArray() + byteArrayOf(0)
    }

    /** SYLT body: enc, "eng", format, content type, descriptor, then (text, time) entries. */
    private fun sylt(entries: List<Pair<String, Long>>, enc: Int = 3, format: Int = 2, content: Int = 1): ByteArray {
        var b = byteArrayOf(enc.toByte()) + ascii("eng") + byteArrayOf(format.toByte(), content.toByte()) + text("", enc, bom = false)
        for ((t, ms) in entries) b += text(t, enc) + be32(ms)
        return b
    }

    private fun id3(vararg frames: ByteArray, v4: Boolean = true, flags: Int = 0): ByteArray {
        val payload = frames.fold(ByteArray(0)) { a, b -> a + b } + ByteArray(20)
        return ascii("ID3") + byteArrayOf(if (v4) 4 else 3, 0, flags.toByte()) + syncsafe(payload.size) + payload
    }

    private val lines = listOf("\nHello there" to 1000L, "\nGeneral Kenobi" to 4500L, "\nYou are a bold one" to 9000L)

    private fun read(bytes: ByteArray) = SyltReader.read(ArrayByteSource(bytes))

    @Test fun utf8InV24() {
        val l = assertNotNull(read(id3(frame("SYLT", sylt(lines, enc = 3), v4 = true))))
        assertTrue(l.isSynchronized)
        assertEquals(listOf("Hello there", "General Kenobi", "You are a bold one"), l.lines.map { it.text })
        assertEquals(listOf(1000L, 4500L, 9000L), l.lines.map { it.timeMs })
    }

    @Test fun latin1InV23() {
        val l = assertNotNull(read(id3(frame("SYLT", sylt(lines, enc = 0), v4 = false), v4 = false)))
        assertEquals(3, l.lines.size)
        assertEquals("General Kenobi", l.lines[1].text)
    }

    @Test fun utf16WithBomLittleEndian() {
        val l = assertNotNull(read(id3(frame("SYLT", sylt(listOf("Grüße" to 500L, "日本語" to 2000L), enc = 1), v4 = true))))
        assertEquals(listOf("Grüße", "日本語"), l.lines.map { it.text })
    }

    @Test fun utf16BeWithoutBom() {
        val l = assertNotNull(read(id3(frame("SYLT", sylt(listOf("Ça va" to 100L, "Bien" to 200L), enc = 2), v4 = true))))
        assertEquals(listOf("Ça va", "Bien"), l.lines.map { it.text })
        assertEquals(listOf(100L, 200L), l.lines.map { it.timeMs })
    }

    @Test fun mpegFrameFormatIsIgnored() {
        assertNull(read(id3(frame("SYLT", sylt(lines, format = 1), v4 = true))))
    }

    @Test fun prefersLyricsContentTypeOverOther() {
        val other = frame("SYLT", sylt(listOf("\nchord" to 1L), content = 0), v4 = true)
        val lyr = frame("SYLT", sylt(lines, content = 1), v4 = true)
        assertEquals("Hello there", assertNotNull(read(id3(other, lyr))).lines.first().text)
    }

    @Test fun sortsByTimeAndDropsEmptyEntries() {
        val l = assertNotNull(read(id3(frame("SYLT", sylt(listOf("b" to 3000L, "\n" to 2000L, "a" to 1000L)), v4 = true))))
        assertEquals(listOf("a", "b"), l.lines.map { it.text })
    }

    @Test fun skipsUnrelatedFramesAndUnsynchronisedFrame() {
        val tit2 = frame("TIT2", byteArrayOf(3) + ascii("Song"), v4 = true)
        // Per-frame unsynchronisation (v2.4 flag 0x02): every 0xFF 0x00 pair collapses to 0xFF.
        val body = sylt(listOf("x" to 0x00FF0000L), enc = 3)
        val escaped = body.flatMap { if (it == 0xFF.toByte()) listOf(it, 0.toByte()) else listOf(it) }.toByteArray()
        val l = assertNotNull(read(id3(tit2, frame("SYLT", escaped, v4 = true, f2 = 0x02))))
        assertEquals(0x00FF0000L, l.lines.single().timeMs)
    }

    @Test fun compressedFrameIsSkipped() {
        assertNull(read(id3(frame("SYLT", sylt(lines), v4 = false, f2 = 0x80), v4 = false)))
    }

    @Test fun malformedAndMissingYieldNull() {
        assertNull(read(ByteArray(0)))
        assertNull(read(ascii("ID3") + byteArrayOf(4, 0, 0) + syncsafe(500)))
        assertNull(read(ascii("fLaC") + ByteArray(40)))
        assertNull(read(id3(frame("TIT2", byteArrayOf(3) + ascii("x"), v4 = true))))
        // Truncated entry: text without its 4-byte timestamp.
        val truncated = byteArrayOf(3) + ascii("eng") + byteArrayOf(2, 1, 0) + ascii("abc") + byteArrayOf(0, 1)
        assertNull(read(id3(frame("SYLT", truncated, v4 = true))))
    }
}

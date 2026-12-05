package de.yurtemre.sonora.shared.library.chapters

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChapterReaderTest {
    private fun be32(v: Long) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
    private fun syncsafe(v: Int) = byteArrayOf(((v shr 21) and 0x7F).toByte(), ((v shr 14) and 0x7F).toByte(), ((v shr 7) and 0x7F).toByte(), (v and 0x7F).toByte())
    private fun ascii(s: String) = s.encodeToByteArray()

    private fun frame(id: String, body: ByteArray, v4: Boolean): ByteArray =
        ascii(id) + (if (v4) syncsafe(body.size) else be32(body.size.toLong())) + byteArrayOf(0, 0) + body

    private fun chap(elem: String, start: Long, end: Long, title: String?, enc: Byte = 3, v4: Boolean = true): ByteArray {
        var body = ascii(elem) + byteArrayOf(0) + be32(start) + be32(end) + be32(0xFFFFFFFFL) + be32(0xFFFFFFFFL)
        if (title != null) {
            val text = when (enc.toInt()) {
                1 -> byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + title.flatMap { listOf(it.code.toByte(), (it.code shr 8).toByte()) }
                else -> title.encodeToByteArray()
            }
            body += frame("TIT2", byteArrayOf(enc) + text, v4)
        }
        return frame("CHAP", body, v4)
    }

    private fun id3(vararg frames: ByteArray, v4: Boolean = true, flags: Int = 0): ByteArray {
        val payload = frames.fold(ByteArray(0)) { a, b -> a + b } + ByteArray(20)
        return ascii("ID3") + byteArrayOf(if (v4) 4 else 3, 0, flags.toByte()) + syncsafe(payload.size) + payload
    }

    private fun atom(type: String, payload: ByteArray) = be32(8L + payload.size) + ascii(type) + payload

    private fun chpl(entries: List<Pair<Long, String>>): ByteArray {
        var p = byteArrayOf(1, 0, 0, 0) + be32(0) + byteArrayOf(entries.size.toByte())
        for ((ms, t) in entries) {
            val h = ms * 10_000L
            val tb = t.encodeToByteArray()
            p += be32(h shr 32) + be32(h and 0xFFFFFFFFL) + byteArrayOf(tb.size.toByte()) + tb
        }
        return atom("chpl", p)
    }

    private fun mp4(entries: List<Pair<Long, String>>, moovFirst: Boolean): ByteArray {
        val ftyp = atom("ftyp", ascii("M4B ") + be32(0) + ascii("M4B "))
        val mdat = atom("mdat", ByteArray(100))
        val moov = atom("moov", atom("mvhd", ByteArray(100)) + atom("udta", chpl(entries)))
        return if (moovFirst) ftyp + moov + mdat else ftyp + mdat + moov
    }

    @Test fun id3v24Chapters() {
        val tag = id3(chap("ch0", 0, 60_000, "Intro"), chap("ch1", 60_000, 150_000, "Part two"))
        val out = ChapterReader.read(ArrayByteSource(tag + ByteArray(50)), durationMs = 200_000)
        assertEquals(listOf(Chapter("Intro", 0, 60_000), Chapter("Part two", 60_000, 150_000)), out)
    }

    @Test fun id3v23NonSyncsafeSizesAndUtf16() {
        val tag = id3(chap("c", 1000, 5000, "日本語", enc = 1, v4 = false), v4 = false)
        val out = ChapterReader.read(ArrayByteSource(tag), 10_000)
        assertEquals(listOf(Chapter("日本語", 1000, 5000)), out)
    }

    @Test fun chaptersSortedAndEndsChained() {
        val tag = id3(chap("b", 30_000, 40_000, "B"), chap("a", 0, 10_000, "A"), chap("dup", 30_000, 35_000, "D"))
        val out = ChapterReader.read(ArrayByteSource(tag), 100_000)
        assertEquals(listOf("A", "B"), out.map { it.title })
        assertEquals(30_000L, out[0].endMs)
        assertEquals(40_000L, out[1].endMs)
    }

    @Test fun blankTitlesGetNumbers() {
        val tag = id3(chap("x", 0, 1000, null), chap("y", 1000, 2000, ""))
        val out = ChapterReader.read(ArrayByteSource(tag), 0)
        assertEquals(listOf("1", "2"), out.map { it.title })
    }

    @Test fun mp4ChplMoovAfterMdat() {
        val out = ChapterReader.read(ArrayByteSource(mp4(listOf(0L to "One", 90_500L to "Two"), moovFirst = false)), 200_000)
        assertEquals(listOf(Chapter("One", 0, 90_500), Chapter("Two", 90_500, 200_000)), out)
    }

    @Test fun mp4ChplMoovFirst() {
        val out = ChapterReader.read(ArrayByteSource(mp4(listOf(0L to "Only"), moovFirst = true)), 0)
        assertEquals(listOf(Chapter("Only", 0, null)), out)
    }

    @Test fun garbageAndTruncationYieldEmpty() {
        assertTrue(ChapterReader.read(ArrayByteSource(ByteArray(0))).isEmpty())
        assertTrue(ChapterReader.read(ArrayByteSource(ascii("not audio at all"))).isEmpty())
        val full = mp4(listOf(0L to "One", 5000L to "Two"), moovFirst = false)
        assertTrue(ChapterReader.read(ArrayByteSource(full.copyOf(full.size - 10))).size <= 2)
        val tag = id3(chap("a", 0, 1000, "A"))
        assertTrue(ChapterReader.read(ArrayByteSource(tag.copyOf(20))).size <= 1)
    }

    @Test fun noChapterFramesIsEmpty() {
        val tag = id3(frame("TIT2", byteArrayOf(3) + ascii("Song"), true))
        assertTrue(ChapterReader.read(ArrayByteSource(tag)).isEmpty())
    }
}

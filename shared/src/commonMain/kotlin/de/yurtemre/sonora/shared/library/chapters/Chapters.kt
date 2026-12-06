package de.yurtemre.sonora.shared.library.chapters

/** An embedded chapter. [endMs] is the next chapter's start (or the file end); null when unknown. */
data class Chapter(val title: String, val startMs: Long, val endMs: Long?)

/** Random-access bytes of a file; implementations must never throw for a read past the end (return less). */
interface ByteSource {
    val length: Long
    fun read(offset: Long, size: Int): ByteArray
}

/** In-memory [ByteSource], used by tests. */
class ArrayByteSource(private val bytes: ByteArray) : ByteSource {
    override val length: Long get() = bytes.size.toLong()
    override fun read(offset: Long, size: Int): ByteArray {
        if (offset < 0 || offset >= bytes.size || size <= 0) return ByteArray(0)
        val end = minOf(bytes.size.toLong(), offset + size).toInt()
        return bytes.copyOfRange(offset.toInt(), end)
    }
}

/**
 * Reads embedded chapters: ID3v2 `CHAP` frames (MP3 and friends) and the MP4 Nero `chpl` atom (M4B/M4A).
 * QuickTime chapter text tracks are not read. Pure and never throws; malformed data yields an empty list.
 */
object ChapterReader {
    private const val MAX_ID3_BYTES = 32 * 1024 * 1024
    private const val MAX_MOOV_BYTES = 16 * 1024 * 1024
    private const val MAX_CHAPTERS = 2000

    fun read(source: ByteSource, durationMs: Long = 0L): List<Chapter> = try {
        val head = source.read(0, 12)
        val raw = when {
            head.size >= 10 && head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte() ->
                readId3(source)
            head.size >= 8 && head.ascii(4, 4) == "ftyp" -> readMp4(source)
            else -> emptyList()
        }
        normalise(raw, durationMs)
    } catch (_: Throwable) {
        emptyList()
    }

    /** Sorted by start, duplicate starts dropped, blank titles numbered, ends chained to the next start. */
    fun normalise(raw: List<Chapter>, durationMs: Long): List<Chapter> {
        val sorted = raw.filter { it.startMs >= 0 }.sortedBy { it.startMs }.distinctBy { it.startMs }.take(MAX_CHAPTERS)
        return sorted.mapIndexed { i, c ->
            val next = sorted.getOrNull(i + 1)?.startMs
            val end = next ?: c.endMs?.takeIf { it > c.startMs } ?: durationMs.takeIf { it > c.startMs }
            Chapter(c.title.trim().ifEmpty { "${i + 1}" }, c.startMs, end)
        }
    }

    // ---- ID3v2 CHAP ----

    private fun readId3(source: ByteSource): List<Chapter> {
        val h = source.read(0, 10)
        if (h.size < 10) return emptyList()
        val major = h[3].toInt()
        if (major !in 3..4) return emptyList()
        val flags = h[5].toInt()
        val size = syncsafe(h, 6)
        if (size <= 0 || size > MAX_ID3_BYTES) return emptyList()
        var tag = source.read(10, size)
        if (flags and 0x80 != 0) tag = unsynchronise(tag)
        var pos = 0
        if (flags and 0x40 != 0 && tag.size >= 4) { // extended header
            val ext = if (major == 4) syncsafe(tag, 0) else u32(tag, 0) + 4
            pos = ext.coerceIn(0, tag.size)
        }
        val out = ArrayList<Chapter>()
        while (pos + 10 <= tag.size && tag[pos].toInt() != 0) {
            val id = tag.ascii(pos, 4)
            val fsize = if (major == 4) syncsafe(tag, pos + 4) else u32(tag, pos + 4)
            val body = pos + 10
            if (fsize < 0 || body + fsize > tag.size) break
            if (id == "CHAP") parseChap(tag.copyOfRange(body, body + fsize), major)?.let(out::add)
            pos = body + fsize
        }
        return out
    }

    private fun parseChap(b: ByteArray, major: Int): Chapter? {
        val nul = b.indexOf(0.toByte())
        if (nul < 0) return null
        var p = nul + 1 // after the element id
        if (p + 16 > b.size) return null
        val start = u32(b, p).toLong() and 0xFFFFFFFFL
        val end = u32(b, p + 4).toLong() and 0xFFFFFFFFL
        p += 16
        var title = ""
        while (p + 10 <= b.size) {
            val id = b.ascii(p, 4)
            val sz = if (major == 4) syncsafe(b, p + 4) else u32(b, p + 4)
            val body = p + 10
            if (sz < 1 || body + sz > b.size) break
            if (id == "TIT2") title = decodeText(b, body, body + sz)
            p = body + sz
        }
        return Chapter(title, start, end.takeIf { it != 0xFFFFFFFFL && it > start })
    }

    private fun unsynchronise(b: ByteArray): ByteArray {
        val out = ByteArray(b.size)
        var n = 0
        var i = 0
        while (i < b.size) {
            out[n++] = b[i]
            if (b[i] == 0xFF.toByte() && i + 1 < b.size && b[i + 1] == 0.toByte()) i++
            i++
        }
        return out.copyOf(n)
    }

    /** ID3 text frame body: encoding byte then text. */
    internal fun decodeText(b: ByteArray, from: Int, to: Int): String {
        if (from >= to) return ""
        val enc = b[from].toInt()
        val data = b.copyOfRange(from + 1, to)
        val text = when (enc) {
            0 -> CharArray(data.size) { (data[it].toInt() and 0xFF).toChar() }.concatToString()
            1 -> decodeUtf16(data, bigEndianDefault = false)
            2 -> decodeUtf16(data, bigEndianDefault = true)
            else -> data.decodeToString()
        }
        return text.trimEnd('\u0000')
    }

    private fun decodeUtf16(d: ByteArray, bigEndianDefault: Boolean): String {
        var be = bigEndianDefault
        var i = 0
        if (d.size >= 2) {
            val b0 = d[0].toInt() and 0xFF
            val b1 = d[1].toInt() and 0xFF
            if (b0 == 0xFE && b1 == 0xFF) { be = true; i = 2 } else if (b0 == 0xFF && b1 == 0xFE) { be = false; i = 2 }
        }
        val sb = StringBuilder()
        while (i + 1 < d.size) {
            val a = d[i].toInt() and 0xFF
            val c = d[i + 1].toInt() and 0xFF
            sb.append((if (be) (a shl 8) or c else (c shl 8) or a).toChar())
            i += 2
        }
        return sb.toString()
    }

    // ---- MP4 chpl ----

    private fun readMp4(source: ByteSource): List<Chapter> {
        val (start, end) = findTopLevel(source, "moov") ?: return emptyList()
        if (end - start > MAX_MOOV_BYTES) return emptyList()
        val data = source.read(start, (end - start).toInt())
        val udta = findChild(data, 0, data.size, "udta") ?: return emptyList()
        val chpl = findChild(data, udta.first, udta.second, "chpl") ?: return emptyList()
        return parseChpl(data, chpl.first, chpl.second)
    }

    /** Payload range (start, end) of the first top-level atom [type], walking headers only. */
    private fun findTopLevel(source: ByteSource, type: String): Pair<Long, Long>? {
        var pos = 0L
        while (pos + 8 <= source.length) {
            val h = source.read(pos, 16)
            if (h.size < 8) return null
            var size = u32(h, 0).toLong() and 0xFFFFFFFFL
            var header = 8
            if (size == 1L) {
                if (h.size < 16) return null
                size = (u32(h, 8).toLong() shl 32) or (u32(h, 12).toLong() and 0xFFFFFFFFL)
                header = 16
            } else if (size == 0L) {
                size = source.length - pos
            }
            if (size < header) return null
            if (h.ascii(4, 4) == type) return (pos + header) to minOf(pos + size, source.length)
            pos += size
        }
        return null
    }

    private fun findChild(b: ByteArray, from: Int, to: Int, type: String): Pair<Int, Int>? {
        var pos = from
        while (pos + 8 <= to) {
            val size = u32(b, pos)
            if (size < 8 || pos + size > to) return null
            if (b.ascii(pos + 4, 4) == type) return (pos + 8) to (pos + size)
            pos += size
        }
        return null
    }

    private fun parseChpl(b: ByteArray, from: Int, to: Int): List<Chapter> {
        var p = from + 4 + 4 // version + flags, reserved
        if (p + 1 > to) return emptyList()
        val count = b[p++].toInt() and 0xFF
        val out = ArrayList<Chapter>()
        repeat(count) {
            if (p + 9 > to) return out
            val hundredNs = (u32(b, p).toLong() shl 32) or (u32(b, p + 4).toLong() and 0xFFFFFFFFL)
            val len = b[p + 8].toInt() and 0xFF
            p += 9
            if (p + len > to) return out
            out.add(Chapter(b.decodeToString(p, p + len), hundredNs / 10_000L, null))
            p += len
        }
        return out
    }

    private fun u32(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)

    private fun syncsafe(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0x7F) shl 21) or ((b[o + 1].toInt() and 0x7F) shl 14) or
            ((b[o + 2].toInt() and 0x7F) shl 7) or (b[o + 3].toInt() and 0x7F)

    private fun ByteArray.ascii(o: Int, n: Int): String = CharArray(n) { (this[o + it].toInt() and 0xFF).toChar() }.concatToString()
}

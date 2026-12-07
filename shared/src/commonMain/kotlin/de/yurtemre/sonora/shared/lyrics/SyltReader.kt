package de.yurtemre.sonora.shared.lyrics

import de.yurtemre.sonora.shared.library.chapters.ByteSource
import de.yurtemre.sonora.shared.model.LyricLine
import de.yurtemre.sonora.shared.model.Lyrics

/**
 * Reads ID3v2.3/2.4 `SYLT` (synchronised lyrics) frames from the start of an MP3 (ROADMAP row 19). Only the
 * millisecond timestamp format is supported; an MPEG-frame frame (format 1) needs the stream's frame layout to
 * convert and is ignored. All four ID3 text encodings are decoded. Each entry becomes one [LyricLine]; the result
 * feeds the same synced-lyrics model as LRC. Pure and never throws: malformed or missing data yields null.
 */
object SyltReader {
    private const val MAX_ID3_BYTES = 32 * 1024 * 1024
    private const val MAX_LINES = 5000
    private const val FORMAT_MS = 2
    private const val CONTENT_LYRICS = 1

    fun read(source: ByteSource): Lyrics? = try {
        readTag(source)
    } catch (_: Throwable) {
        null
    }

    private fun readTag(source: ByteSource): Lyrics? {
        val h = source.read(0, 10)
        if (h.size < 10 || h.ascii(0, 3) != "ID3") return null
        val major = h[3].toInt()
        if (major !in 3..4) return null
        val flags = h[5].toInt()
        val size = syncsafe(h, 6)
        if (size <= 0 || size > MAX_ID3_BYTES) return null
        var tag = source.read(10, size)
        if (flags and 0x80 != 0) tag = unsynchronise(tag)
        var pos = 0
        if (flags and 0x40 != 0 && tag.size >= 4) {
            val ext = if (major == 4) syncsafe(tag, 0) else u32(tag, 0) + 4
            pos = ext.coerceIn(0, tag.size)
        }
        var best: Lyrics? = null
        while (pos + 10 <= tag.size && tag[pos].toInt() != 0) {
            val id = tag.ascii(pos, 4)
            val fsize = if (major == 4) syncsafe(tag, pos + 4) else u32(tag, pos + 4)
            val body = pos + 10
            if (fsize < 0 || body + fsize > tag.size) break
            if (id == "SYLT") {
                val parsed = frameBody(tag, body, fsize, tag[pos + 9].toInt() and 0xFF, major)
                if (parsed != null) {
                    if (parsed.contentType == CONTENT_LYRICS) return parsed.lyrics
                    if (best == null) best = parsed.lyrics
                }
            }
            pos = body + fsize
        }
        return best
    }

    private class Parsed(val lyrics: Lyrics, val contentType: Int)

    /** Applies the frame-level flags (grouping, unsynchronisation, data length), skipping compressed/encrypted frames. */
    private fun frameBody(tag: ByteArray, start: Int, len: Int, f2: Int, major: Int): Parsed? {
        var from = start
        var unsync = false
        if (major == 4) {
            if (f2 and 0x0C != 0) return null // compression or encryption
            if (f2 and 0x40 != 0) from += 1
            if (f2 and 0x01 != 0) from += 4
            unsync = f2 and 0x02 != 0
        } else {
            if (f2 and 0xC0 != 0) return null
            if (f2 and 0x20 != 0) from += 1
        }
        val end = start + len
        if (from >= end) return null
        var b = tag.copyOfRange(from, end)
        if (unsync) b = unsynchronise(b)
        return parseSylt(b)
    }

    private fun parseSylt(b: ByteArray): Parsed? {
        if (b.size < 7) return null
        val enc = b[0].toInt()
        if (enc !in 0..3) return null
        val format = b[4].toInt() and 0xFF
        val contentType = b[5].toInt() and 0xFF
        if (format != FORMAT_MS) return null
        val cursor = Cursor(b, 6, enc)
        cursor.readString() ?: return null // content descriptor
        val out = ArrayList<LyricLine>()
        while (cursor.pos < b.size && out.size < MAX_LINES) {
            val text = cursor.readString() ?: break
            if (cursor.pos + 4 > b.size) break
            val ms = u32(b, cursor.pos).toLong() and 0xFFFFFFFFL
            cursor.pos += 4
            val line = text.replace("\r", "").trim(' ', '\n', '\t', '\u0000')
            if (line.isNotEmpty()) out += LyricLine(ms, line)
        }
        if (out.isEmpty()) return null
        return Parsed(Lyrics(out.sortedBy { it.timeMs }, isSynchronized = true), contentType)
    }

    private class Cursor(val b: ByteArray, var pos: Int, val enc: Int) {
        private var bigEndian = enc == 2

        /** One terminated string in the frame's encoding, or null when no terminator (or data) is left. */
        fun readString(): String? {
            if (pos >= b.size) return null
            val wide = enc == 1 || enc == 2
            var i = pos
            if (wide) {
                while (i + 1 < b.size && !(b[i].toInt() == 0 && b[i + 1].toInt() == 0)) i += 2
                if (i + 1 >= b.size) return null
            } else {
                while (i < b.size && b[i].toInt() != 0) i++
                if (i >= b.size) return null
            }
            val raw = b.copyOfRange(pos, i)
            pos = i + if (wide) 2 else 1
            return when (enc) {
                0 -> CharArray(raw.size) { (raw[it].toInt() and 0xFF).toChar() }.concatToString()
                1, 2 -> decodeUtf16(raw)
                else -> raw.decodeToString()
            }
        }

        private fun decodeUtf16(d: ByteArray): String {
            var i = 0
            if (d.size >= 2) {
                val b0 = d[0].toInt() and 0xFF
                val b1 = d[1].toInt() and 0xFF
                if (b0 == 0xFE && b1 == 0xFF) { bigEndian = true; i = 2 } else if (b0 == 0xFF && b1 == 0xFE) { bigEndian = false; i = 2 }
            }
            val sb = StringBuilder()
            while (i + 1 < d.size) {
                val a = d[i].toInt() and 0xFF
                val c = d[i + 1].toInt() and 0xFF
                sb.append((if (bigEndian) (a shl 8) or c else (c shl 8) or a).toChar())
                i += 2
            }
            return sb.toString()
        }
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

    private fun u32(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)

    private fun syncsafe(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0x7F) shl 21) or ((b[o + 1].toInt() and 0x7F) shl 14) or ((b[o + 2].toInt() and 0x7F) shl 7) or (b[o + 3].toInt() and 0x7F)

    private fun ByteArray.ascii(o: Int, n: Int): String = CharArray(n) { (this[o + it].toInt() and 0xFF).toChar() }.concatToString()
}

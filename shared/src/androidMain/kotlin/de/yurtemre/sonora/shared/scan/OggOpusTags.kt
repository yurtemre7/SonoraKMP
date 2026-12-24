package de.yurtemre.sonora.shared.scan

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** An Ogg Opus file whose layout the comment writer can't handle safely (it never guesses). */
open class OggOpusException(message: String) : IOException(message)

/** A page of the stream fails its CRC: the file is damaged, and a rewrite would hide that behind a fresh CRC. */
class OggOpusDamagedException(message: String) : OggOpusException(message)

/** Ogg's CRC-32: polynomial 0x04C11DB7, initial value 0, not reflected, no final XOR (RFC 3533). */
internal object OggCrc {
    private val TABLE = IntArray(256) { i ->
        var r = i shl 24
        repeat(8) { r = if (r and 0x80000000.toInt() != 0) (r shl 1) xor 0x04C11DB7 else r shl 1 }
        r
    }

    fun update(crc: Int, b: ByteArray, off: Int = 0, len: Int = b.size): Int {
        var c = crc
        for (i in off until off + len) c = (c shl 8) xor TABLE[((c ushr 24) xor (b[i].toInt() and 0xFF)) and 0xFF]
        return c
    }
}

/** One Ogg page. [lacing] holds the segment sizes (0..255); [body] their bytes, in order. */
internal class OggPage(
    val headerType: Int,
    val granule: Long,
    val serial: Int,
    var sequence: Int,
    val lacing: IntArray,
    val body: ByteArray,
    /** The CRC stored in the page as read (0 for a page built here). */
    val storedCrc: Int = 0,
) {
    val continued: Boolean get() = headerType and 0x01 != 0
    val endsStream: Boolean get() = headerType and 0x04 != 0
    val beginsStream: Boolean get() = headerType and 0x02 != 0

    /** The page bytes with a freshly computed CRC. */
    fun encode(): ByteArray {
        val out = ByteArray(27 + lacing.size + body.size)
        "OggS".forEachIndexed { i, c -> out[i] = c.code.toByte() }
        out[4] = 0
        out[5] = headerType.toByte()
        putLe(out, 6, granule, 8)
        putLe(out, 14, serial.toLong(), 4)
        putLe(out, 18, sequence.toLong(), 4)
        // CRC field (22..25) stays zero while computing.
        out[26] = lacing.size.toByte()
        lacing.forEachIndexed { i, l -> out[27 + i] = l.toByte() }
        body.copyInto(out, 27 + lacing.size)
        putLe(out, 22, OggCrc.update(0, out).toLong() and 0xFFFFFFFFL, 4)
        return out
    }

    /** True when the CRC stored in the page matches its bytes. */
    fun crcValid(): Boolean {
        val e = encode()
        val computed = (e[22].toInt() and 0xFF) or ((e[23].toInt() and 0xFF) shl 8) or ((e[24].toInt() and 0xFF) shl 16) or ((e[25].toInt() and 0xFF) shl 24)
        return computed == storedCrc
    }

    companion object {
        /** The next page of [input], or null at a clean end of stream. Throws on anything that is not an Ogg page. */
        fun read(input: InputStream): OggPage? {
            val h = ByteArray(27)
            val first = readFully(input, h)
            if (first == 0) return null
            if (first < 27) throw OggOpusException("truncated Ogg page header")
            if (h[0] != 'O'.code.toByte() || h[1] != 'g'.code.toByte() || h[2] != 'g'.code.toByte() || h[3] != 'S'.code.toByte()) {
                throw OggOpusException("not an Ogg page (bad capture pattern)")
            }
            if (h[4].toInt() != 0) throw OggOpusException("unsupported Ogg version ${h[4]}")
            val segments = h[26].toInt() and 0xFF
            val lacingBytes = ByteArray(segments)
            if (readFully(input, lacingBytes) < segments) throw OggOpusException("truncated Ogg segment table")
            val lacing = IntArray(segments) { lacingBytes[it].toInt() and 0xFF }
            val body = ByteArray(lacing.sum())
            if (readFully(input, body) < body.size) throw OggOpusException("truncated Ogg page body")
            return OggPage(
                headerType = h[5].toInt() and 0xFF,
                granule = getLe(h, 6, 8),
                serial = getLe(h, 14, 4).toInt(),
                sequence = getLe(h, 18, 4).toInt(),
                lacing = lacing,
                body = body,
                storedCrc = getLe(h, 22, 4).toInt(),
            )
        }

        private fun readFully(input: InputStream, b: ByteArray): Int {
            var n = 0
            while (n < b.size) {
                val r = input.read(b, n, b.size - n)
                if (r < 0) break
                n += r
            }
            return n
        }

        private fun putLe(b: ByteArray, at: Int, v: Long, n: Int) {
            for (i in 0 until n) b[at + i] = (v ushr (8 * i)).toByte()
        }

        private fun getLe(b: ByteArray, at: Int, n: Int): Long {
            var v = 0L
            for (i in 0 until n) v = v or ((b[at + i].toLong() and 0xFF) shl (8 * i))
            return v
        }
    }
}

/**
 * A Vorbis comment block (the body of `OpusTags`). Comments are kept as raw bytes, so every comment this app does not
 * edit (and the vendor string, and any binary data after the comments) is written back byte for byte.
 */
class VorbisComments internal constructor(
    var vendor: ByteArray,
    private val entries: MutableList<ByteArray>,
    private val trailing: ByteArray,
) {
    /** Every value of [key] (case-insensitive), in file order. */
    fun values(key: String): List<String> = entries.mapNotNull { e ->
        val eq = e.indexOf('='.code.toByte())
        if (eq <= 0) null else if (String(e, 0, eq, Charsets.US_ASCII).equals(key, ignoreCase = true)) String(e, eq + 1, e.size - eq - 1, Charsets.UTF_8) else null
    }

    /** The first non-blank value of the first of [keys] that has one. */
    fun first(vararg keys: String): String? = keys.firstNotNullOfOrNull { k -> values(k).firstOrNull { it.isNotBlank() } }

    /** Removes every comment of [keys] (case-insensitive). */
    fun remove(vararg keys: String) {
        entries.removeAll { e ->
            val eq = e.indexOf('='.code.toByte())
            eq > 0 && keys.any { String(e, 0, eq, Charsets.US_ASCII).equals(it, ignoreCase = true) }
        }
    }

    fun add(key: String, value: String) {
        entries += "$key=$value".toByteArray(Charsets.UTF_8)
    }

    /** Replaces every comment of [keys] by one `keys[0]=value`, or removes them when [value] is empty. */
    fun set(value: String, vararg keys: String) {
        remove(*keys)
        if (value.isNotEmpty()) add(keys.first(), value)
    }

    val size: Int get() = entries.size

    /** What the comments take up in the file, page headers included (a cover can outweigh the sound). */
    internal val bytesInFile: Long get() {
        val packet = 16L + vendor.size + entries.sumOf { it.size + 4L } + trailing.size
        return packet + packet / 255 + 1 + 27 * (packet / (255 * 255) + 1)
    }

    /** The packet: [magic], vendor, comment count, comments, then the preserved trailing bytes. */
    fun encode(magic: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(magic)
        le32(out, vendor.size)
        out.write(vendor)
        le32(out, entries.size)
        entries.forEach { le32(out, it.size); out.write(it) }
        out.write(trailing)
        return out.toByteArray()
    }

    companion object {
        fun parse(packet: ByteArray, magicLength: Int): VorbisComments {
            var pos = magicLength
            fun int(): Int {
                if (pos + 4 > packet.size) throw OggOpusException("comment header cut off")
                val v = (packet[pos].toInt() and 0xFF) or ((packet[pos + 1].toInt() and 0xFF) shl 8) or
                    ((packet[pos + 2].toInt() and 0xFF) shl 16) or ((packet[pos + 3].toInt() and 0xFF) shl 24)
                pos += 4
                return v
            }
            fun bytes(n: Int): ByteArray {
                if (n < 0 || pos + n > packet.size) throw OggOpusException("comment header cut off")
                return packet.copyOfRange(pos, pos + n).also { pos += n }
            }
            val vendor = bytes(int())
            val count = int()
            if (count < 0 || count > packet.size / 4) throw OggOpusException("bad comment count $count")
            val list = ArrayList<ByteArray>(count)
            repeat(count) { list += bytes(int()) }
            return VorbisComments(vendor, list, packet.copyOfRange(pos, packet.size))
        }

        private fun le32(out: ByteArrayOutputStream, v: Int) {
            out.write(v and 0xFF); out.write((v ushr 8) and 0xFF); out.write((v ushr 16) and 0xFF); out.write((v ushr 24) and 0xFF)
        }
    }
}

/**
 * Reads and rewrites the comment header (`OpusTags`) of an Ogg Opus file (RFC 7845), streaming: only the two header
 * packets are held in memory. jaudiotagger has no Opus reader, so the editors use this for Opus, including Opus inside
 * `.ogg`.
 *
 * The rewrite keeps the ID header page as it is, re-paginates the new comment packet from page 1 (it starts on its own
 * page, and its last page carries nothing else, so audio starts on a fresh page as before), then copies every audio
 * page unchanged except its sequence number and CRC: granule positions and audio packets stay byte-identical.
 * Chained or multiplexed streams, and files where audio shares the comment page, are refused, never guessed at.
 */
object OggOpusTags {
    private val OPUS_HEAD = "OpusHead".toByteArray(Charsets.US_ASCII)
    private val OPUS_TAGS = "OpusTags".toByteArray(Charsets.US_ASCII)

    /** A comment header bigger than this is treated as damage (cover art is far smaller). */
    private const val MAX_TAGS = 64 * 1024 * 1024

    /** [crcOk] is false when the ID page or a comment page fails its CRC; [tagsEos] when the last comment page ends the stream. */
    private class Header(val idPage: OggPage, val tagsPacket: ByteArray, val serial: Int, val crcOk: Boolean, val tagsEos: Boolean)

    private fun readHeader(input: InputStream): Header {
        val id = OggPage.read(input) ?: throw OggOpusException("empty file")
        if (!id.beginsStream) throw OggOpusException("first page does not begin a stream")
        // The ID header is one packet that fills the first page alone.
        if (id.lacing.isEmpty() || id.lacing.last() == 255 || id.lacing.dropLast(1).any { it < 255 }) {
            throw OggOpusException("the first page holds more than the Opus ID header")
        }
        if (id.body.size < 8 || !id.body.copyOfRange(0, 8).contentEquals(OPUS_HEAD)) throw OggOpusException("not an Ogg Opus stream")
        val tags = ByteArrayOutputStream()
        var crcOk = id.crcValid()
        var first = true
        while (true) {
            val page = OggPage.read(input) ?: throw OggOpusException("the stream ends inside the comment header")
            if (page.serial != id.serial) throw OggOpusException("multiplexed Ogg streams are not supported")
            if (first && page.continued) throw OggOpusException("the comment header does not start a page")
            first = false
            if (!page.crcValid()) crcOk = false
            var off = 0
            for (i in page.lacing.indices) {
                val len = page.lacing[i]
                tags.write(page.body, off, len)
                off += len
                if (tags.size() > MAX_TAGS) throw OggOpusException("comment header too large")
                if (len < 255) {
                    if (i != page.lacing.lastIndex) throw OggOpusException("audio data shares the comment header page")
                    val packet = tags.toByteArray()
                    if (packet.size < 8 || !packet.copyOfRange(0, 8).contentEquals(OPUS_TAGS)) throw OggOpusException("missing OpusTags header")
                    return Header(id, packet, id.serial, crcOk, page.endsStream)
                }
            }
        }
    }

    /** The comments of the Opus stream in [input]. Throws [OggOpusException] or [IOException]. */
    fun read(input: InputStream): VorbisComments = VorbisComments.parse(readHeader(input).tagsPacket, OPUS_TAGS.size)

    fun read(file: File): VorbisComments = file.inputStream().buffered().use(::read)

    /**
     * Playback duration from the last page's granule position: (granule − pre-skip) samples at 48 kHz
     * (RFC 7845). Walks page headers only, seeking over bodies. Returns null — never a guess — for
     * anything but one well-formed stream ending in an EOS page: chained/multiplexed streams, a
     * truncated tail, or a granule that doesn't cover the pre-skip. Never throws.
     */
    fun durationMs(file: File): Long? = try {
        java.io.RandomAccessFile(file, "r").use { raf ->
            val length = raf.length()
            var serial = 0
            var preSkip = 0L
            var lastGranule = -1L
            var sawEos = false
            var first = true
            while (raf.filePointer < length) {
                val header = ByteArray(27)
                raf.readFully(header)
                if (header[0] != 'O'.code.toByte() || header[1] != 'g'.code.toByte() ||
                    header[2] != 'g'.code.toByte() || header[3] != 'S'.code.toByte() || header[4].toInt() != 0
                ) return null
                val type = header[5].toInt() and 0xFF
                val granule = (0 until 8).fold(0L) { acc, i -> acc or ((header[6 + i].toLong() and 0xFF) shl (8 * i)) }
                val pageSerial = (0 until 4).fold(0) { acc, i -> acc or ((header[14 + i].toInt() and 0xFF) shl (8 * i)) }
                val segments = header[26].toInt() and 0xFF
                val lacing = ByteArray(segments).also { raf.readFully(it) }
                val bodySize = lacing.sumOf { it.toInt() and 0xFF }
                if (raf.filePointer + bodySize > length) return null
                if (first) {
                    if (type and 0x02 == 0 || bodySize < 12) return null
                    val body = ByteArray(bodySize).also { raf.readFully(it) }
                    if (!body.copyOfRange(0, 8).contentEquals(OPUS_HEAD)) return null
                    preSkip = ((body[10].toInt() and 0xFF) or ((body[11].toInt() and 0xFF) shl 8)).toLong()
                    serial = pageSerial
                    first = false
                } else {
                    if (pageSerial != serial || type and 0x02 != 0) return null // chained or multiplexed
                    raf.seek(raf.filePointer + bodySize)
                }
                if (granule >= 0) lastGranule = granule
                sawEos = type and 0x04 != 0
            }
            if (!sawEos || lastGranule <= preSkip) null
            else ((lastGranule - preSkip) * 1000 / 48_000).takeIf { it > 0 }
        }
    } catch (_: Throwable) {
        null
    }

    /**
     * Copies the Opus stream from [input] to [output] with its comments replaced by what [edit] makes of them.
     * Throws (and the caller drops [output]) on any layout it won't touch.
     */
    fun rewrite(input: InputStream, output: OutputStream, edit: (VorbisComments) -> Unit) {
        val h = readHeader(input)
        // Every page is re-CRCed below: a page that fails its stored CRC now is refused, never silently "repaired".
        if (!h.crcOk) throw OggOpusDamagedException("a header page fails its CRC")
        val comments = VorbisComments.parse(h.tagsPacket, OPUS_TAGS.size)
        edit(comments)
        h.idPage.sequence = 0
        output.write(h.idPage.encode())
        val tagPages = paginate(comments.encode(OPUS_TAGS), h.serial, firstSequence = 1, endsStream = h.tagsEos)
        tagPages.forEach { output.write(it.encode()) }
        var sequence = 1 + tagPages.size
        while (true) {
            val page = OggPage.read(input) ?: break
            if (page.serial != h.serial || page.beginsStream) throw OggOpusException("chained or multiplexed Ogg streams are not supported")
            if (!page.crcValid()) throw OggOpusDamagedException("audio page ${page.sequence} fails its CRC")
            page.sequence = sequence++
            output.write(page.encode())
        }
        output.flush()
    }

    /** Rewrites [file] (a private copy) in place through a sibling temp file. */
    fun rewrite(file: File, edit: (VorbisComments) -> Unit) {
        val tmp = File(file.parentFile, "${file.name}.opustags")
        try {
            file.inputStream().buffered().use { i -> tmp.outputStream().buffered().use { o -> rewrite(i, o, edit) } }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
            }
        } finally {
            tmp.delete()
        }
    }

    /**
     * Pages for one header packet: 255 segments per page, continuation flag from the second page on. As libogg does,
     * a page on which no packet ends has granule -1 and the page that ends the packet granule 0; [endsStream] keeps the
     * end-of-stream flag on the last page (a file of headers only).
     */
    internal fun paginate(packet: ByteArray, serial: Int, firstSequence: Int, endsStream: Boolean = false): List<OggPage> {
        val lacing = ArrayList<Int>(packet.size / 255 + 1)
        repeat(packet.size / 255) { lacing += 255 }
        lacing += packet.size % 255 // a packet of a multiple of 255 bytes ends with a 0 segment
        val pages = ArrayList<OggPage>()
        var off = 0
        val chunks = lacing.chunked(255)
        chunks.forEachIndexed { i, chunk ->
            val len = chunk.sum()
            val last = i == chunks.lastIndex
            pages += OggPage(
                headerType = (if (i == 0) 0 else 0x01) or (if (last && endsStream) 0x04 else 0),
                granule = if (last) 0 else -1L,
                serial = serial,
                sequence = firstSequence + i,
                lacing = chunk.toIntArray(),
                body = packet.copyOfRange(off, off + len),
            )
            off += len
        }
        return pages
    }

    // ---- cover art: METADATA_BLOCK_PICTURE (a base64 FLAC picture block) ----

    const val PICTURE_KEY = "METADATA_BLOCK_PICTURE"

    /** A FLAC picture block for [data] ([mime] `image/jpeg` or `image/png`) as picture type [type] (3: front cover). */
    fun pictureBlock(data: ByteArray, mime: String, type: Int = 3): ByteArray {
        val out = ByteArrayOutputStream()
        fun be32(v: Int) { out.write((v ushr 24) and 0xFF); out.write((v ushr 16) and 0xFF); out.write((v ushr 8) and 0xFF); out.write(v and 0xFF) }
        val m = mime.toByteArray(Charsets.US_ASCII)
        be32(type)
        be32(m.size); out.write(m)
        be32(0) // description
        be32(0); be32(0); be32(0); be32(0) // width, height, depth, colours: unknown
        be32(data.size); out.write(data)
        return out.toByteArray()
    }

    /** The picture bytes of a FLAC picture block, or null when it is damaged. */
    fun pictureData(block: ByteArray): ByteArray? = try {
        val bb = java.nio.ByteBuffer.wrap(block)
        bb.int // picture type
        skip(bb, bb.int) // mime (read the length first, then move past it)
        skip(bb, bb.int) // description
        skip(bb, 16) // width, height, depth, colours
        val len = bb.int
        if (len <= 0 || len > bb.remaining()) null else ByteArray(len).also { bb.get(it) }
    } catch (_: RuntimeException) {
        null
    }

    private fun skip(bb: java.nio.ByteBuffer, n: Int) {
        if (n < 0 || n > bb.remaining()) throw IndexOutOfBoundsException("picture block cut off")
        bb.position(bb.position() + n)
    }

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    fun encodePicture(block: ByteArray): String = kotlin.io.encoding.Base64.Default.encode(block)

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    fun decodePicture(value: String): ByteArray? = try {
        // Some taggers write it without the trailing '=' padding.
        kotlin.io.encoding.Base64.Mime.withPadding(kotlin.io.encoding.Base64.PaddingOption.PRESENT_OPTIONAL).decode(value.trim())
    } catch (_: IllegalArgumentException) {
        null
    }

    /** The first embedded picture of [comments], or null. */
    fun picture(comments: VorbisComments): ByteArray? =
        comments.values(PICTURE_KEY).firstNotNullOfOrNull { v -> decodePicture(v)?.let(::pictureData) }

    /** Used by tests: every page of [input], with whether its CRC is right. */
    internal fun pages(input: InputStream): List<OggPage> = generateSequence { OggPage.read(input) }.toList()
}

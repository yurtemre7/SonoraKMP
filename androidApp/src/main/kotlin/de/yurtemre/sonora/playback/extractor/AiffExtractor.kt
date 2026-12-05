package de.yurtemre.sonora.playback.extractor

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import java.io.EOFException
import kotlin.math.roundToInt

/** Parsed 'COMM' chunk of an AIFF/AIFC file. */
@OptIn(UnstableApi::class)
internal data class AiffFormat(
    val channels: Int,
    val frames: Long,
    val bitDepth: Int,
    val sampleRate: Int,
    /** 'sowt' (AIFC little-endian) rather than the AIFF default big-endian. */
    val littleEndian: Boolean,
) {
    val bytesPerSample: Int get() = (bitDepth + 7) / 8
    val bytesPerFrame: Int get() = bytesPerSample * channels

    /** Media3 PCM encoding the chunk data maps to. 8-bit is converted to unsigned in [AiffExtractor]. */
    val pcmEncoding: Int
        get() = when (bytesPerSample) {
            1 -> C.ENCODING_PCM_8BIT
            2 -> if (littleEndian) C.ENCODING_PCM_16BIT else C.ENCODING_PCM_16BIT_BIG_ENDIAN
            3 -> if (littleEndian) C.ENCODING_PCM_24BIT else C.ENCODING_PCM_24BIT_BIG_ENDIAN
            else -> if (littleEndian) C.ENCODING_PCM_32BIT else C.ENCODING_PCM_32BIT_BIG_ENDIAN
        }
}

@OptIn(UnstableApi::class)
internal object AiffParsing {
    /** Decodes an IEEE 754 80-bit extended float (big-endian) at [offset]. */
    fun parseExtended(b: ByteArray, offset: Int): Double {
        val se = ((b[offset].toInt() and 0xFF) shl 8) or (b[offset + 1].toInt() and 0xFF)
        val negative = se and 0x8000 != 0
        val exp = se and 0x7FFF
        var mant = 0L
        for (i in 0 until 8) mant = (mant shl 8) or (b[offset + 2 + i].toLong() and 0xFF)
        if (exp == 0 && mant == 0L) return 0.0
        if (exp == 0x7FFF) return if (negative) Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY
        // mant is unsigned with an explicit integer bit: value = mant * 2^(exp - 16383 - 63)
        val m = (mant ushr 1).toDouble() * 2.0 + (mant and 1L).toDouble()
        val v = Math.scalb(m, exp - 16383 - 63)
        return if (negative) -v else v
    }

    /**
     * Parses a COMM chunk body ([data], [size] bytes). [aifc] selects the AIFC layout with a compression type.
     * Throws [ParserException] for compressed AIFC or unsupported parameters.
     */
    fun parseComm(data: ByteArray, size: Int, aifc: Boolean): AiffFormat {
        if (size < 18 || (aifc && size < 22)) throw ParserException.createForMalformedContainer("AIFF COMM too short", null)
        val channels = ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)
        var frames = 0L
        for (i in 2 until 6) frames = (frames shl 8) or (data[i].toLong() and 0xFF)
        val bits = ((data[6].toInt() and 0xFF) shl 8) or (data[7].toInt() and 0xFF)
        val rate = parseExtended(data, 8)
        var little = false
        if (aifc) {
            when (val type = String(data, 18, 4, Charsets.ISO_8859_1)) {
                "NONE" -> {}
                "sowt" -> little = true
                else -> throw ParserException.createForUnsupportedContainerFeature("Compressed AIFC ($type) is not supported")
            }
        }
        if (channels < 1 || bits < 1 || bits > 32 || !(rate >= 1.0 && rate <= 768_000.0)) {
            throw ParserException.createForMalformedContainer("Unsupported AIFF parameters", null)
        }
        return AiffFormat(channels, frames, bits, rate.roundToInt(), little)
    }
}

/** Media3 [Extractor] for uncompressed AIFF / AIFC ('NONE', 'sowt') PCM. Emits raw PCM; DefaultAudioSink converts endianness. */
@OptIn(UnstableApi::class)
class AiffExtractor : Extractor {
    private var output: ExtractorOutput? = null
    private var track: TrackOutput? = null
    private var aifc = false
    private var formRead = false
    private var format: AiffFormat? = null
    private var ssndStart = -1L
    private var ssndSize = 0L
    private var headerDone = false
    private var dataStart = 0L
    private var dataSize = 0L
    private var bytesRead = 0L
    private val buffer = ParsableByteArray(MAX_SAMPLE_BYTES)

    override fun sniff(input: ExtractorInput): Boolean {
        val h = ByteArray(12)
        input.peekFully(h, 0, 12)
        return String(h, 0, 4, Charsets.ISO_8859_1) == "FORM" &&
            String(h, 8, 4, Charsets.ISO_8859_1).let { it == "AIFF" || it == "AIFC" }
    }

    override fun init(output: ExtractorOutput) {
        this.output = output
        track = output.track(0, C.TRACK_TYPE_AUDIO)
        output.endTracks()
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        if (!headerDone) return readHeader(input, seekPosition)
        val f = format!!
        val remaining = dataSize - bytesRead
        if (remaining <= 0) return Extractor.RESULT_END_OF_INPUT
        val frameBytes = f.bytesPerFrame
        val toRead = (minOf(remaining, MAX_SAMPLE_BYTES.toLong()).toInt() / frameBytes) * frameBytes
        if (toRead <= 0) return Extractor.RESULT_END_OF_INPUT
        try {
            input.readFully(buffer.data, 0, toRead)
        } catch (_: EOFException) {
            return Extractor.RESULT_END_OF_INPUT
        }
        // AIFF 8-bit is signed; Android PCM 8-bit is unsigned.
        if (f.bytesPerSample == 1) for (i in 0 until toRead) buffer.data[i] = (buffer.data[i].toInt() xor 0x80).toByte()
        buffer.position = 0
        buffer.setLimit(toRead)
        val t = track!!
        t.sampleData(buffer, toRead)
        t.sampleMetadata(timeUsAt(bytesRead), C.BUFFER_FLAG_KEY_FRAME, toRead, 0, null)
        bytesRead += toRead
        return Extractor.RESULT_CONTINUE
    }

    private fun readHeader(input: ExtractorInput, seekPosition: PositionHolder): Int {
        if (!formRead) {
            val h = ByteArray(12)
            input.readFully(h, 0, 12)
            aifc = String(h, 8, 4, Charsets.ISO_8859_1) == "AIFC"
            formRead = true
        }
        while (true) {
            if (format != null && ssndStart >= 0) return finishHeader(input, seekPosition)
            val h = ByteArray(8)
            try {
                input.readFully(h, 0, 8)
            } catch (e: EOFException) {
                throw ParserException.createForMalformedContainer("AIFF has no COMM/SSND", e)
            }
            val id = String(h, 0, 4, Charsets.ISO_8859_1)
            var size = 0L
            for (i in 4 until 8) size = (size shl 8) or (h[i].toLong() and 0xFF)
            when (id) {
                "COMM" -> {
                    if (size > 4096) throw ParserException.createForMalformedContainer("COMM too large", null)
                    val body = ByteArray(size.toInt())
                    input.readFully(body, 0, body.size)
                    format = AiffParsing.parseComm(body, body.size, aifc)
                    if (size % 2L == 1L) input.skipFully(1)
                }
                "SSND" -> {
                    if (size < 8) throw ParserException.createForMalformedContainer("SSND too short", null)
                    val hdr = ByteArray(8)
                    input.readFully(hdr, 0, 8)
                    var offset = 0L
                    for (i in 0 until 4) offset = (offset shl 8) or (hdr[i].toLong() and 0xFF) // blockSize (hdr[4..7]) is ignored
                    ssndStart = input.position + offset
                    ssndSize = (size - 8 - offset).coerceAtLeast(0)
                    if (format == null) {
                        // COMM comes after the sound data: skip over it; finishHeader seeks back.
                        val skip = size - 8 + (size and 1L)
                        val len = input.length
                        if (len != C.LENGTH_UNSET.toLong() && input.position + skip > len) {
                            throw ParserException.createForMalformedContainer("COMM missing before truncated SSND", null)
                        }
                        if (skip > Int.MAX_VALUE) throw ParserException.createForMalformedContainer("SSND too large", null)
                        input.skipFully(skip.toInt())
                    }
                }
                else -> {
                    val skip = size + (size and 1L)
                    if (skip > Int.MAX_VALUE) throw ParserException.createForMalformedContainer("Chunk too large", null)
                    input.skipFully(skip.toInt())
                }
            }
        }
    }

    private fun finishHeader(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val f = format!!
        if (input.position != ssndStart) {
            if (ssndStart < input.position) {
                seekPosition.position = ssndStart
                return Extractor.RESULT_SEEK
            }
            input.skipFully((ssndStart - input.position).toInt())
        }
        var size = ssndSize
        val len = input.length
        if (len != C.LENGTH_UNSET.toLong()) size = minOf(size, (len - ssndStart).coerceAtLeast(0))
        val declared = f.frames * f.bytesPerFrame
        if (declared in 1 until size) size = declared
        size -= size % f.bytesPerFrame
        dataStart = ssndStart
        dataSize = size
        bytesRead = 0
        headerDone = true
        track!!.format(
            Format.Builder()
                .setSampleMimeType(MimeTypes.AUDIO_RAW)
                .setPcmEncoding(f.pcmEncoding)
                .setChannelCount(f.channels)
                .setSampleRate(f.sampleRate)
                .setAverageBitrate(f.sampleRate * f.bytesPerFrame * 8)
                .setMaxInputSize(MAX_SAMPLE_BYTES)
                .build(),
        )
        output!!.seekMap(AiffSeekMap(f, dataStart, dataSize))
        return Extractor.RESULT_CONTINUE
    }

    override fun seek(position: Long, timeUs: Long) {
        if (headerDone) bytesRead = (position - dataStart).coerceIn(0, dataSize)
    }

    override fun release() {}

    private fun timeUsAt(bytes: Long): Long = bytes / format!!.bytesPerFrame * 1_000_000L / format!!.sampleRate

    private class AiffSeekMap(val f: AiffFormat, val dataStart: Long, val dataSize: Long) : SeekMap {
        private val durationUs = dataSize / f.bytesPerFrame * 1_000_000L / f.sampleRate
        override fun isSeekable() = true
        override fun getDurationUs() = durationUs
        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            val totalFrames = dataSize / f.bytesPerFrame
            val frame = (timeUs.coerceAtLeast(0) * f.sampleRate / 1_000_000L).coerceIn(0, totalFrames)
            return SeekMap.SeekPoints(SeekPoint(frame * 1_000_000L / f.sampleRate, dataStart + frame * f.bytesPerFrame))
        }
    }

    private companion object {
        const val MAX_SAMPLE_BYTES = 32 * 1024
    }
}

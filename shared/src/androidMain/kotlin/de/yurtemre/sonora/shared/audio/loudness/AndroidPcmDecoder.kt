package de.yurtemre.sonora.shared.audio.loudness

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decodes a file to float PCM with the platform's own codecs (MediaExtractor + MediaCodec); nothing is bundled,
 * so a format the device cannot decode simply fails (the song is marked failed, never retried until it changes).
 * Output may be 16-bit, 24-bit packed, 32-bit or float depending on the codec; all are converted to planar floats.
 */
class AndroidPcmDecoder : PcmDecoder {
    override fun open(path: String): PcmStream = AndroidPcmStream(path)
}

internal class AndroidPcmStream(path: String) : PcmStream {
    private val extractor = MediaExtractor()
    private var codec: MediaCodec? = null
    private val info = MediaCodec.BufferInfo()
    private var inputDone = false
    private var outputDone = false
    private var encoding = AudioFormat.ENCODING_PCM_16BIT
    override var sampleRate: Int = 0
        private set
    override var channelCount: Int = 0
        private set

    /** Frames read in the first output buffer, held until [read] hands them out. */
    private var first: PcmChunk? = null

    init {
        try {
            if (!File(path).canRead()) throw PcmUnavailableException("cannot be read: $path") // card out, access taken away
            FileInputStream(File(path)).use { extractor.setDataSource(it.fd) }
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("no audio track")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            // Ask for float output where the platform allows it; codecs that ignore the request keep 16-bit. Not for
            // audio/raw (WAV): there the key says what the samples in the file are, and must stay true.
            if (mime != MediaFormat.MIMETYPE_AUDIO_RAW) format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT)
            codec = MediaCodec.createDecoderByType(mime).also {
                it.configure(format, null, null, 0)
                it.start()
            }
            first = pump() // blocks until the output format is known
            if (sampleRate <= 0 || channelCount <= 0) error("no output format")
        } catch (t: Throwable) {
            close()
            throw notNow(t) ?: t
        }
    }

    override fun read(): PcmChunk? {
        first?.let { first = null; return it }
        return try {
            pump()
        } catch (e: MediaCodec.CodecException) {
            throw notNow(e) ?: e
        }
    }

    /** The phone took the decoder away or has none free (music plays, the camera is open): not the file's fault. */
    private fun notNow(t: Throwable): PcmUnavailableException? = (t as? MediaCodec.CodecException)
        ?.takeIf {
            it.isTransient || it.isRecoverable || it.errorCode == MediaCodec.CodecException.ERROR_INSUFFICIENT_RESOURCE ||
                it.errorCode == MediaCodec.CodecException.ERROR_RECLAIMED
        }
        ?.let { PcmUnavailableException("no decoder right now", it, noDecoder = true) }

    /** Hands the codec all it takes, so that it goes on decoding while the last chunk is being listened to. */
    private fun feed(c: MediaCodec) {
        while (!inputDone) {
            val i = c.dequeueInputBuffer(0)
            if (i < 0) return
            val n = extractor.readSampleData(c.getInputBuffer(i)!!, 0)
            if (n < 0) {
                c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                inputDone = true
            } else {
                c.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                extractor.advance()
            }
        }
    }

    /** Feeds the codec until it yields PCM; null once the stream ended. */
    private fun pump(): PcmChunk? {
        val c = codec ?: return null
        var idle = 0 // consecutive rounds without progress; a codec that never answers must not hang the worker
        while (!outputDone) {
            if (++idle > MAX_IDLE_ROUNDS) error("decoder stalled")
            feed(c)
            val o = c.dequeueOutputBuffer(info, TIMEOUT_US)
            when {
                o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { applyFormat(c.outputFormat); idle = 0 }
                o >= 0 -> {
                    idle = 0
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    val chunk = if (info.size > 0 && channelCount > 0) {
                        val buf = c.getOutputBuffer(o)!!
                        buf.position(info.offset).limit(info.offset + info.size)
                        toPlanar(buf, info.size, encoding, channelCount)
                    } else null
                    c.releaseOutputBuffer(o, false)
                    if (chunk != null && chunk.frames > 0) return chunk
                }
            }
        }
        return null
    }

    private fun applyFormat(f: MediaFormat) {
        val rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        // The meter is built once per file; a mid-stream change of layout cannot be measured.
        if (sampleRate != 0 && (rate != sampleRate || ch != channelCount)) error("output format changed mid-stream")
        sampleRate = rate
        channelCount = ch
        encoding = if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) f.getInteger(MediaFormat.KEY_PCM_ENCODING)
        else AudioFormat.ENCODING_PCM_16BIT
    }

    override fun close() {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        codec = null
        runCatching { extractor.release() }
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
        const val MAX_IDLE_ROUNDS = 1_000 // about 10 s at TIMEOUT_US per dequeue

        // AudioFormat.ENCODING_PCM_24BIT_PACKED / ENCODING_PCM_32BIT exist from API 31; a codec only reports them there.
        const val ENCODING_24BIT_PACKED = 21
        const val ENCODING_32BIT = 22

        /** Interleaved little-endian PCM in any supported [encoding] to planar floats. Unsupported encodings throw. */
        fun toPlanar(src: ByteBuffer, size: Int, encoding: Int, channels: Int): PcmChunk {
            val b = src.order(ByteOrder.LITTLE_ENDIAN)
            val bytes = bytesPerSample(encoding)
            val frames = size / (bytes * channels)
            val out = Array(channels) { FloatArray(frames) }
            var p = b.position()
            for (f in 0 until frames) {
                for (c in 0 until channels) {
                    out[c][f] = when (encoding) {
                        AudioFormat.ENCODING_PCM_FLOAT -> b.getFloat(p)
                        AudioFormat.ENCODING_PCM_16BIT -> b.getShort(p) / 32768f
                        ENCODING_24BIT_PACKED -> pcm24(b, p) / 8388608f
                        ENCODING_32BIT -> (b.getInt(p) / 2147483648.0).toFloat()
                        else -> error("unsupported PCM encoding $encoding")
                    }
                    p += bytes
                }
            }
            return PcmChunk(out, frames)
        }

        fun bytesPerSample(encoding: Int): Int = when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> 2
            AudioFormat.ENCODING_PCM_FLOAT, ENCODING_32BIT -> 4
            ENCODING_24BIT_PACKED -> 3
            else -> error("unsupported PCM encoding $encoding")
        }

        /** Signed 24-bit little-endian sample at [p]. */
        fun pcm24(b: ByteBuffer, p: Int): Int {
            val v = (b.get(p).toInt() and 0xFF) or ((b.get(p + 1).toInt() and 0xFF) shl 8) or (b.get(p + 2).toInt() shl 16)
            return v // the top byte is sign-extended by the last (signed) get
        }
    }
}

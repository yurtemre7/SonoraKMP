package de.yurtemre.sonora.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.roundToInt

private const val PCM16_SCALE = 32768f

/**
 * First in the sink ([AudioChain.forSink]): ExoPlayer hands the chain 16-bit samples, which have no room above full
 * scale. As floats a boost can go over it and a later stage can take it back (D-144).
 */
@OptIn(UnstableApi::class)
class Pcm16ToFloatProcessor : BaseAudioProcessor() {
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) AudioFormat.NOT_SET
        else AudioFormat(inputAudioFormat.sampleRate, inputAudioFormat.channelCount, C.ENCODING_PCM_FLOAT)

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val out = replaceOutputBuffer(inputBuffer.remaining() * 2)
        while (inputBuffer.remaining() >= 2) out.putFloat(inputBuffer.short / PCM16_SCALE)
        out.flip()
    }
}

/**
 * Last in the sink: back to the 16 bits of the song. The exact inverse of [Pcm16ToFloatProcessor], so a song that no
 * stage changed comes out bit for bit. Skipped when [keepFloats] says so while a stream is configured (D-152).
 */
@OptIn(UnstableApi::class)
class FloatToPcm16Processor(private val keepFloats: () -> Boolean = { false }) : BaseAudioProcessor() {
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT || keepFloats()) AudioFormat.NOT_SET
        else AudioFormat(inputAudioFormat.sampleRate, inputAudioFormat.channelCount, C.ENCODING_PCM_16BIT)

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val out = replaceOutputBuffer(inputBuffer.remaining() / 2)
        while (inputBuffer.remaining() >= 4) {
            val sample = inputBuffer.float.let { if (it.isNaN()) 0f else it * PCM16_SCALE }
            out.putShort(sample.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
        }
        out.flip()
    }
}

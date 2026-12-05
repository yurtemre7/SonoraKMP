package de.yurtemre.sonora.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Placeholder gain stage (PR 0 of docs/AUDIO_DESIGN.md). Accepts PCM_16BIT and PCM_FLOAT, outputs the encoding it
 * receives, and is inactive while [gain] is neutral (1.0), so ExoPlayer skips it and playback is byte-identical.
 * The gain is not wired to anything yet; ReplayGain stays in [VolumeComposer] until the loudness PRs.
 * Change [gain] only before configure/flush; the active state is read on configuration.
 */
@OptIn(UnstableApi::class)
class SonoraGainProcessor : BaseAudioProcessor() {
    @Volatile
    var gain: Float = 1f

    override fun isActive(): Boolean = super.isActive() && gain != 1f

    @Throws(UnhandledAudioFormatException::class)
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val g = gain
        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> while (inputBuffer.remaining() >= 2) {
                val s = (inputBuffer.short * g).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out.putShort(s.toShort())
            }
            else -> while (inputBuffer.remaining() >= 4) out.putFloat(inputBuffer.float * g)
        }
        out.flip()
    }
}

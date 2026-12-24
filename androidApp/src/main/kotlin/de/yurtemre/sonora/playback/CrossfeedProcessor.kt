package de.yurtemre.sonora.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import de.yurtemre.sonora.shared.audio.CrossfeedFilter
import de.yurtemre.sonora.shared.audio.GainMath
import de.yurtemre.sonora.shared.model.CrossfeedStrength
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Bauer-style crossfeed stage (PR 3d of docs/AUDIO_DESIGN.md), stereo only, PCM_16BIT and PCM_FLOAT in and out.
 * Non-stereo (or other encoding) input leaves the processor inactive, so it is skipped. [strength] may be set from any
 * thread. Always active once configured for stereo PCM (never overrides `isActive()`), passing input through unchanged
 * when [CrossfeedStrength.Off] so any strength change (including Off <-> active) takes effect at the start of the next
 * buffer.
 */
@OptIn(UnstableApi::class)
class CrossfeedProcessor : BaseAudioProcessor() {
    @Volatile
    var strength: CrossfeedStrength = CrossfeedStrength.Off

    private var filter: CrossfeedFilter? = null
    private var filterStrength = CrossfeedStrength.Off
    private var filterFormat = AudioFormat.NOT_SET
    private var endedNormally = false
    private val frame = FloatArray(2)

    @Throws(UnhandledAudioFormatException::class)
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        // NOT_SET makes the processor inactive (skipped); throwing would fail the whole sink configuration.
        if (inputAudioFormat.channelCount != 2) return AudioFormat.NOT_SET
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            return AudioFormat.NOT_SET
        }
        return inputAudioFormat
    }

    override fun onQueueEndOfStream() { endedNormally = true }

    /** Keeps the filter between two songs without a gap, like [ParametricEqProcessor.onFlush]. */
    override fun onFlush(streamMetadata: StreamMetadata) {
        if (!endedNormally || inputAudioFormat != filterFormat) filter = null
        endedNormally = false
        filterFormat = inputAudioFormat
    }

    override fun onReset() {
        filter = null
        endedNormally = false
        filterFormat = AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val s = strength
        val out = replaceOutputBuffer(size)
        if (s == CrossfeedStrength.Off) {
            filter = null
            filterStrength = CrossfeedStrength.Off
            out.put(inputBuffer)
            out.flip()
            return
        }
        var f = filter
        if (f == null || filterStrength != s) {
            f = CrossfeedFilter(s, inputAudioFormat.sampleRate)
            filter = f
            filterStrength = s
        }
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) {
            while (inputBuffer.remaining() >= 4) {
                f.process(inputBuffer.short / 32768f, inputBuffer.short / 32768f, frame)
                out.putShort(toShort(frame[0]))
                out.putShort(toShort(frame[1]))
            }
        } else {
            while (inputBuffer.remaining() >= 8) {
                f.process(inputBuffer.float, inputBuffer.float, frame)
                out.putFloat(frame[0])
                out.putFloat(frame[1])
            }
        }
        out.flip()
    }

    private fun toShort(v: Float): Short =
        (GainMath.softLimit(v) * 32768f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

    companion object {
        /** Process-wide instance registered in [AudioChain.shared] at app start and fed by [CrossfeedController]. */
        val shared: CrossfeedProcessor = CrossfeedProcessor()
    }
}

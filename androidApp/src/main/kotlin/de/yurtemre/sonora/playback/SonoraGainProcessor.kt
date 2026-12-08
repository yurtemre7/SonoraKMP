package de.yurtemre.sonora.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import de.yurtemre.sonora.shared.audio.GainMath
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Gain stage (PR 4e of docs/AUDIO_DESIGN.md): ReplayGain times the user preamp as one linear factor. Accepts
 * PCM_16BIT and PCM_FLOAT and outputs the encoding it receives. On PCM_16BIT, applies [GainMath.softLimit] when the
 * gain is above 0 dB so samples do not hard-clip to Short before reaching downstream stages; on PCM_FLOAT, preserves
 * full floating-point headroom so downstream EQ cuts can recover peaks and [TailLimiterProcessor] soft-limits once at
 * the chain tail. Always active once configured, so a gain that changes later (next track) needs no sink
 * reconfiguration; at exactly 1.0 the input is copied unchanged.
 *
 * The target may be set from any thread. [setGain] with `immediate = false` ramps over [RAMP_MS] (no click for a
 * mode or preamp change mid-song); `immediate = true` takes effect from the next processed frame, which is how
 * [GainSchedule] switches exactly at a track boundary. A flush (seek, reconfigure) adopts the target at once.
 */
@OptIn(UnstableApi::class)
class SonoraGainProcessor : BaseAudioProcessor() {
    @Volatile private var target = 1f
    @Volatile private var jumpEpoch = 0

    // Processing-thread state.
    private var seenEpoch = 0
    private var current = 1f
    private var rampTo = 1f
    private var rampStep = 0f
    private var rampFrames = 1

    /** Target linear gain; setting it ramps. */
    var gain: Float
        get() = target
        set(value) = setGain(value, immediate = false)

    fun setGain(linear: Float, immediate: Boolean) {
        target = if (linear.isFinite()) linear.coerceIn(0f, GainMath.MAX_LINEAR) else 1f
        if (immediate) jumpEpoch++
    }

    @Throws(UnhandledAudioFormatException::class)
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            // NOT_SET makes the processor inactive (skipped); throwing would fail the whole sink configuration.
            return AudioFormat.NOT_SET
        }
        rampFrames = max(1, inputAudioFormat.sampleRate * RAMP_MS / 1000)
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: StreamMetadata) {
        seenEpoch = jumpEpoch
        current = target
        rampTo = current
        rampStep = 0f
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val epoch = jumpEpoch // read before target: the writer stores the target first
        val t = target
        if (epoch != seenEpoch) {
            seenEpoch = epoch
            current = t
            rampTo = t
            rampStep = 0f
        }
        if (t != rampTo) {
            rampTo = t
            rampStep = (t - current) / rampFrames
        }
        if (current == t && t == 1f) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        val is16 = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT
        val channels = inputAudioFormat.channelCount
        val frameBytes = channels * (if (is16) 2 else 4)
        while (inputBuffer.remaining() >= frameBytes) {
            if (current != t) {
                current = if (rampStep > 0f) min(current + rampStep, t) else max(current + rampStep, t)
            }
            val g = current
            val limit = g > 1f
            for (c in 0 until channels) {
                if (is16) {
                    val x = inputBuffer.short / PCM16_SCALE
                    val y = GainMath.apply(x, g, limit) * PCM16_SCALE
                    out.putShort(y.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                } else {
                    // Float headroom is preserved through EQ/crossfeed and soft-limited once at TailLimiterProcessor.
                    out.putFloat(inputBuffer.float * g)
                }
            }
        }
        // A trailing partial frame cannot occur for whole-frame sink input; pass any remainder through unchanged.
        if (inputBuffer.hasRemaining()) out.put(inputBuffer)
        out.flip()
    }

    private companion object {
        const val RAMP_MS = 5
        const val PCM16_SCALE = 32768f
    }
}

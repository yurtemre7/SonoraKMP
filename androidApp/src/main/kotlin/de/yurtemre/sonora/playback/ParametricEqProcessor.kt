package de.yurtemre.sonora.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import de.yurtemre.sonora.shared.audio.GainMath
import de.yurtemre.sonora.shared.audio.eq.Biquad
import de.yurtemre.sonora.shared.audio.eq.BiquadCoefficients
import de.yurtemre.sonora.shared.audio.eq.BiquadState
import de.yurtemre.sonora.shared.audio.eq.EqProfile
import de.yurtemre.sonora.shared.audio.eq.EqResponse
import java.nio.ByteBuffer
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Parametric EQ stage (PR 3b of docs/AUDIO_DESIGN.md): a linear preamp followed by up to 10 RBJ biquads per channel.
 * Accepts PCM_16BIT and PCM_FLOAT and outputs the encoding it receives.
 *
 * [profile] may be set from any thread. The processing thread picks up the new immutable snapshot at the start of the
 * next buffer and designs the coefficients for the current stream sample rate (so every stream rate is correct and a
 * change never races [onConfigure]). While the filter count is unchanged the filter state is kept, so live edits do
 * not click. Always active once configured for a supported PCM format (never overrides `isActive()`), passing input
 * through unchanged when [EqProfile.isFlat] is true so toggling between flat and non-flat takes effect immediately at
 * the start of the next buffer.
 */
@OptIn(UnstableApi::class)
class ParametricEqProcessor : BaseAudioProcessor() {
    @Volatile
    var profile: EqProfile = EqProfile()

    /** Snapshot the processing thread last applied (processing-thread only). */
    private var applied: EqProfile? = null
    private var preampGain = 1f

    /** Whether the applied profile lifts some frequency above its input level (processing thread only). */
    internal var canBoost = false
        private set
    private var states: Array<Array<BiquadState>> = emptyArray() // [channel][filter]
    private var channel = 0

    /** Format [states] belong to, and whether the stream before a flush was played to its end. */
    private var stateFormat = AudioFormat.NOT_SET
    private var endedNormally = false

    @Throws(UnhandledAudioFormatException::class)
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            // NOT_SET makes the processor inactive (skipped); throwing would fail the whole sink configuration.
            return AudioFormat.NOT_SET
        }
        return inputAudioFormat // the end of the previous stream may still pass through: nothing changes before the flush
    }

    override fun onQueueEndOfStream() { endedNormally = true }

    /**
     * The sink also flushes between two songs that play without a gap. The filters then keep their memory: clearing it
     * in the middle of a wave is a click. After a seek (no end of stream) or in another format they start clean.
     */
    override fun onFlush(streamMetadata: StreamMetadata) {
        if (!endedNormally || inputAudioFormat != stateFormat) {
            applied = null // coefficients depend on the stream sample rate
            states = emptyArray()
        }
        endedNormally = false
        stateFormat = inputAudioFormat
        channel = 0
    }

    override fun onReset() {
        endedNormally = false
        stateFormat = AudioFormat.NOT_SET
        applied = null
        states = emptyArray()
        channel = 0
        preampGain = 1f
        canBoost = false
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val p = profile
        if (p.isFlat) {
            if (applied !== p) {
                applied = p
                states = emptyArray()
                channel = 0
                preampGain = 1f
                canBoost = false
            }
            val out = replaceOutputBuffer(size)
            out.put(inputBuffer)
            out.flip()
            return
        }
        sync(p)
        val out = replaceOutputBuffer(size)
        val channels = inputAudioFormat.channelCount
        val g = preampGain
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) {
            val limit = canBoost
            while (inputBuffer.remaining() >= 2) {
                val x = inputBuffer.short / 32768f
                // Only soft-limit on PCM_16BIT when the EQ can produce net positive boost (> 0 dB);
                // otherwise quantize directly so neutral/attenuating profiles do not waveshape peaks in (0.9, 1.0].
                val filtered = filter(x * g)
                val y = if (limit) GainMath.softLimit(filtered) else filtered
                out.putShort((y * 32768f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                channel = if (channel + 1 >= channels) 0 else channel + 1
            }
        } else {
            while (inputBuffer.remaining() >= 4) {
                out.putFloat(filter(inputBuffer.float * g))
                channel = if (channel + 1 >= channels) 0 else channel + 1
            }
        }
        out.flip()
    }

    companion object {
        /** Process-wide instance registered in [AudioChain.shared] at app start and fed by [AudioEffects]. */
        val shared: ParametricEqProcessor = ParametricEqProcessor()
    }

    private fun filter(x: Float): Float {
        var v = x
        val chain = states[channel]
        for (s in chain) v = s.process(v)
        return v
    }

    /** Applies [p] on the processing thread when it differs from the last applied snapshot. */
    private fun sync(p: EqProfile) {
        if (p === applied && states.size == inputAudioFormat.channelCount) return
        val rate = inputAudioFormat.sampleRate
        val channels = inputAudioFormat.channelCount
        val coeffs = p.effectiveFilters.map { Biquad.design(it, rate) }
            .map { if (Biquad.isStable(it)) it else BiquadCoefficients.Identity }
        preampGain = 10.0.pow(p.preampDb / 20.0).toFloat()
        canBoost = p.preampDb - EqResponse.autoPreampDb(p.effectiveFilters, rate) > 0.01
        if (states.size != channels || states.firstOrNull()?.size != coeffs.size) {
            states = Array(channels) { Array(coeffs.size) { i -> BiquadState(coeffs[i]) } }
        } else {
            for (ch in states) for (i in coeffs.indices) ch[i].setCoefficients(coeffs[i])
        }
        applied = p
    }
}

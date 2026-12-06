package de.yurtemre.sonora.shared.audio

import de.yurtemre.sonora.shared.model.CrossfeedStrength
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow

/**
 * Bauer-style (bs2b) crossfeed math (PR 3d of docs/AUDIO_DESIGN.md). Each ear gets its own channel plus a low-passed
 * copy of the opposite channel, then the sum is scaled so fully correlated (mono) low frequencies keep their level:
 *
 *   outL = (inL + c * lowpass(inR)) / (1 + c),  outR = (inR + c * lowpass(inL)) / (1 + c)
 *
 * Highs lose up to 1 / (1 + c) of level (the head shadow), the bass of a mono signal is unchanged.
 */
object CrossfeedMath {
    /** Cutoff of the crossfeed low-pass in Hz and crossfeed level relative to the direct signal in dB (bs2b presets). */
    data class Params(val cutoffHz: Double, val feedDb: Double) {
        /** Linear gain of the crossfed (low-passed) signal. */
        val feedGain: Double get() = 10.0.pow(-feedDb / 20.0)
    }

    fun params(strength: CrossfeedStrength): Params? = when (strength) {
        CrossfeedStrength.Off -> null
        CrossfeedStrength.Low -> Params(700.0, 9.5)
        CrossfeedStrength.Medium -> Params(700.0, 6.0)
        CrossfeedStrength.High -> Params(700.0, 4.5)
    }

    /** One-pole low-pass smoothing factor for [cutoffHz] at [sampleRate] (0..1). */
    fun alpha(cutoffHz: Double, sampleRate: Int): Double {
        if (sampleRate <= 0) return 1.0
        return 1.0 - exp(-2.0 * PI * cutoffHz / sampleRate)
    }
}

/** Stateful stereo crossfeed filter for one stream; [process] is allocation free. */
class CrossfeedFilter(strength: CrossfeedStrength, sampleRate: Int) {
    private val alpha: Float
    private val feed: Float
    private val norm: Float
    private var lowL = 0f
    private var lowR = 0f

    init {
        val p = requireNotNull(CrossfeedMath.params(strength)) { "crossfeed strength must not be Off" }
        alpha = CrossfeedMath.alpha(p.cutoffHz, sampleRate).toFloat()
        feed = p.feedGain.toFloat()
        norm = 1f / (1f + feed)
    }

    /** Filters one frame; writes left to out[0] and right to out[1]. */
    fun process(left: Float, right: Float, out: FloatArray) {
        lowL += alpha * (left - lowL)
        lowR += alpha * (right - lowR)
        out[0] = (left + feed * lowR) * norm
        out[1] = (right + feed * lowL) * norm
    }

    fun reset() {
        lowL = 0f
        lowR = 0f
    }
}

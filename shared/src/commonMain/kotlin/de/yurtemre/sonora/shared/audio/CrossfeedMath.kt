package de.yurtemre.sonora.shared.audio

import de.yurtemre.sonora.shared.model.CrossfeedStrength
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow

/**
 * Loudness-preserving Bauer-style (bs2b) complementary-shelf crossfeed math (PR 3d of docs/AUDIO_DESIGN.md).
 * Each channel subtracts a fraction `k = feed / (1 + feed)` of its own low-passed signal and adds the same fraction
 * of the opposite channel's low-passed signal:
 *
 *   outL = inL + k * (lowpass(inR) - lowpass(inL))
 *   outR = inR + k * (lowpass(inL) - lowpass(inR))
 *
 * Properties:
 * - 0.00 dB flat mono response across 20 Hz–20 kHz (`inL == inR` implies `lowL == lowR`, so `out == in`).
 * - 0.00 dB high-frequency direct level (`lowL, lowR -> 0`, no -2.5..-4.1 dB treble cut).
 * - Exact `feed` low-frequency crossfeed ratio (`k / (1 - k) = feed`).
 * - Single-sine steady-state peak <= 1.0 for inputs in [-1, 1]; anti-phase step transients can briefly exceed 1.0
 *   (caught by soft-limiting on output).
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

/**
 * Stateful stereo complementary-shelf bs2b crossfeed filter for one stream; [process] is allocation free.
 * Preserves 0.00 dB mono across all frequencies, 0.00 dB high-frequency direct level, and exact `feed`
 * low-frequency crossfeed ratio (`k / (1 - k) = feed`).
 */
class CrossfeedFilter(strength: CrossfeedStrength, sampleRate: Int) {
    private val alpha: Float
    private val k: Float
    private var lowL = 0f
    private var lowR = 0f

    init {
        val p = requireNotNull(CrossfeedMath.params(strength)) { "crossfeed strength must not be Off" }
        alpha = CrossfeedMath.alpha(p.cutoffHz, sampleRate).toFloat()
        val feed = p.feedGain.toFloat()
        k = feed / (1f + feed)
    }

    /** Filters one frame; writes left to out[0] and right to out[1]. */
    fun process(left: Float, right: Float, out: FloatArray) {
        lowL += alpha * (left - lowL)
        lowR += alpha * (right - lowR)
        out[0] = left + k * (lowR - lowL)
        out[1] = right + k * (lowL - lowR)
    }

    fun reset() {
        lowL = 0f
        lowR = 0f
    }
}

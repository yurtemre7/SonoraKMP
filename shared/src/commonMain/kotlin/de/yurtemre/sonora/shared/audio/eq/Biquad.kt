package de.yurtemre.sonora.shared.audio.eq

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class EqFilterType { PEAK, LOW_SHELF, HIGH_SHELF, LOW_PASS, HIGH_PASS }

/** Normalised biquad coefficients (a0 == 1): y = b0 x + b1 x1 + b2 x2 - a1 y1 - a2 y2. */
data class BiquadCoefficients(
    val b0: Double,
    val b1: Double,
    val b2: Double,
    val a1: Double,
    val a2: Double,
) {
    companion object {
        val Identity = BiquadCoefficients(1.0, 0.0, 0.0, 0.0, 0.0)
    }
}

/** RBJ audio-EQ-cookbook coefficient design. */
object Biquad {
    const val DEFAULT_SHELF_Q = 0.707

    /** Designs a filter for [sampleRate]. Frequency is clamped below Nyquist, Q to a positive minimum. */
    fun design(
        type: EqFilterType,
        sampleRate: Int,
        freqHz: Double,
        gainDb: Double,
        q: Double,
    ): BiquadCoefficients {
        require(sampleRate > 0) { "sampleRate must be positive" }
        val f = freqHz.coerceIn(1.0, sampleRate * 0.49)
        val qq = if (q.isFinite() && q > 0.01) q else 0.01
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * f / sampleRate
        val cosW = cos(w0)
        val alpha = sin(w0) / (2.0 * qq)
        val b0: Double
        val b1: Double
        val b2: Double
        val a0: Double
        val a1: Double
        val a2: Double
        when (type) {
            EqFilterType.PEAK -> {
                b0 = 1 + alpha * a; b1 = -2 * cosW; b2 = 1 - alpha * a
                a0 = 1 + alpha / a; a1 = -2 * cosW; a2 = 1 - alpha / a
            }
            EqFilterType.LOW_SHELF -> {
                val beta = 2 * sqrt(a) * alpha
                b0 = a * ((a + 1) - (a - 1) * cosW + beta)
                b1 = 2 * a * ((a - 1) - (a + 1) * cosW)
                b2 = a * ((a + 1) - (a - 1) * cosW - beta)
                a0 = (a + 1) + (a - 1) * cosW + beta
                a1 = -2 * ((a - 1) + (a + 1) * cosW)
                a2 = (a + 1) + (a - 1) * cosW - beta
            }
            EqFilterType.HIGH_SHELF -> {
                val beta = 2 * sqrt(a) * alpha
                b0 = a * ((a + 1) + (a - 1) * cosW + beta)
                b1 = -2 * a * ((a - 1) + (a + 1) * cosW)
                b2 = a * ((a + 1) + (a - 1) * cosW - beta)
                a0 = (a + 1) - (a - 1) * cosW + beta
                a1 = 2 * ((a - 1) - (a + 1) * cosW)
                a2 = (a + 1) - (a - 1) * cosW - beta
            }
            EqFilterType.LOW_PASS -> {
                b0 = (1 - cosW) / 2; b1 = 1 - cosW; b2 = (1 - cosW) / 2
                a0 = 1 + alpha; a1 = -2 * cosW; a2 = 1 - alpha
            }
            EqFilterType.HIGH_PASS -> {
                b0 = (1 + cosW) / 2; b1 = -(1 + cosW); b2 = (1 + cosW) / 2
                a0 = 1 + alpha; a1 = -2 * cosW; a2 = 1 - alpha
            }
        }
        return BiquadCoefficients(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
    }

    fun design(filter: EqFilter, sampleRate: Int): BiquadCoefficients =
        design(filter.type, sampleRate, filter.freqHz, filter.gainDb, filter.q)

    /** Stable iff both poles are inside the unit circle (Jury criterion). */
    fun isStable(c: BiquadCoefficients): Boolean =
        abs(c.a2) < 1.0 && abs(c.a1) < 1.0 + c.a2
}

/** Transposed direct form II state for one channel. Not thread-safe. */
class BiquadState(coefficients: BiquadCoefficients = BiquadCoefficients.Identity) {
    private var c = coefficients
    private var z1 = 0.0
    private var z2 = 0.0

    fun setCoefficients(coefficients: BiquadCoefficients) { c = coefficients }

    fun reset() { z1 = 0.0; z2 = 0.0 }

    fun process(x: Float): Float {
        val xd = x.toDouble()
        val y = c.b0 * xd + z1
        z1 = c.b1 * xd - c.a1 * y + z2
        z2 = c.b2 * xd - c.a2 * y
        return y.toFloat()
    }

    fun process(buf: FloatArray, offset: Int = 0, length: Int = buf.size - offset) {
        val end = min(buf.size, offset + length)
        for (i in offset until end) buf[i] = process(buf[i])
    }
}

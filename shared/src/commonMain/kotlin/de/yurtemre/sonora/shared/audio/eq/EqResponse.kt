package de.yurtemre.sonora.shared.audio.eq

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

object EqResponse {
    /** Magnitude in dB of one set of coefficients at [freqHz]. */
    fun magnitudeDb(c: BiquadCoefficients, sampleRate: Int, freqHz: Double): Double {
        val w = 2.0 * PI * freqHz / sampleRate
        val c1 = cos(w); val s1 = sin(w)
        val c2 = cos(2 * w); val s2 = sin(2 * w)
        val nr = c.b0 + c.b1 * c1 + c.b2 * c2
        val ni = -(c.b1 * s1 + c.b2 * s2)
        val dr = 1.0 + c.a1 * c1 + c.a2 * c2
        val di = -(c.a1 * s1 + c.a2 * s2)
        val num = nr * nr + ni * ni
        val den = dr * dr + di * di
        return 10.0 * log10(max(num, 1e-300) / max(den, 1e-300))
    }

    /** Summed response of [filters] (cascade) at [freqHz], excluding preamp. */
    fun magnitudeDb(filters: List<EqFilter>, sampleRate: Int, freqHz: Double): Double =
        filters.sumOf { magnitudeDb(Biquad.design(it, sampleRate), sampleRate, freqHz) }

    /** [points] log-spaced frequencies from [minHz] to [maxHz] inclusive. */
    fun logGrid(points: Int = 128, minHz: Double = 20.0, maxHz: Double = 20_000.0): DoubleArray {
        require(points >= 2) { "points must be >= 2" }
        val ratio = maxHz / minHz
        return DoubleArray(points) { minHz * ratio.pow(it.toDouble() / (points - 1)) }
    }

    /** Response in dB on [grid]; [preampDb] is added to every point. */
    fun responseDb(
        filters: List<EqFilter>,
        sampleRate: Int = 48_000,
        grid: DoubleArray = logGrid(),
        preampDb: Double = 0.0,
    ): DoubleArray {
        val coeffs = filters.map { Biquad.design(it, sampleRate) }
        return DoubleArray(grid.size) { i ->
            preampDb + coeffs.sumOf { magnitudeDb(it, sampleRate, grid[i]) }
        }
    }

    /** Preamp that avoids clipping: minus the largest positive peak of the response (0 if none). */
    fun autoPreampDb(filters: List<EqFilter>, sampleRate: Int = 48_000): Double {
        if (filters.isEmpty()) return 0.0
        val peak = responseDb(filters, sampleRate, logGrid(512)).max()
        return if (peak > 0.0) -peak else 0.0
    }
}

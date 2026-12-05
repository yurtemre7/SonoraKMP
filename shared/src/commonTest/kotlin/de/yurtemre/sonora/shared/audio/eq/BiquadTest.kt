package de.yurtemre.sonora.shared.audio.eq

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BiquadTest {
    private fun assertNear(expected: Double, actual: Double, tol: Double, msg: String = "") =
        assertTrue(abs(expected - actual) <= tol, "$msg expected $expected but was $actual (tol $tol)")

    @Test fun peakingCoefficientsMatchHandComputedRbj() {
        // +6 dB, 1 kHz, Q 1 @ 48 kHz; values computed independently from the cookbook formulas.
        val c = Biquad.design(EqFilterType.PEAK, 48_000, 1000.0, 6.0, 1.0)
        assertNear(1.043953086990335, c.b0, 1e-9)
        assertNear(-1.8953207239365961, c.b1, 1e-9)
        assertNear(0.8677222847598566, c.b2, 1e-9)
        assertNear(-1.8953207239365961, c.a1, 1e-9)
        assertNear(0.9116753717501915, c.a2, 1e-9)
    }

    @Test fun peakingGainAtCentreFrequency() {
        val c = Biquad.design(EqFilterType.PEAK, 48_000, 1000.0, 6.0, 1.0)
        assertNear(6.0, EqResponse.magnitudeDb(c, 48_000, 1000.0), 0.05)
        val f = EqFilter(EqFilterType.PEAK, 1000.0, 6.0, 1.0)
        assertNear(6.0, EqResponse.magnitudeDb(listOf(f), 48_000, 1000.0), 0.05)
        // Far away the response returns to flat.
        assertNear(0.0, EqResponse.magnitudeDb(c, 48_000, 20.0), 0.1)
        assertNear(0.0, EqResponse.magnitudeDb(c, 48_000, 20_000.0), 0.5)
    }

    @Test fun zeroGainIsIdentity() {
        for (t in listOf(EqFilterType.PEAK, EqFilterType.LOW_SHELF, EqFilterType.HIGH_SHELF)) {
            val c = Biquad.design(t, 44_100, 3000.0, 0.0, 0.9)
            assertNear(1.0, c.b0, 1e-9)
            assertNear(c.a1, c.b1, 1e-9)
            assertNear(c.a2, c.b2, 1e-9)
        }
    }

    @Test fun shelfGainsAtExtremes() {
        val ls = Biquad.design(EqFilterType.LOW_SHELF, 48_000, 1000.0, 10.0, 0.707)
        assertNear(10.0, EqResponse.magnitudeDb(ls, 48_000, 20.0), 0.05)
        assertNear(5.0, EqResponse.magnitudeDb(ls, 48_000, 1000.0), 0.05, "midpoint is half gain")
        assertNear(0.0, EqResponse.magnitudeDb(ls, 48_000, 20_000.0), 0.05)
        val hs = Biquad.design(EqFilterType.HIGH_SHELF, 48_000, 1000.0, 10.0, 0.707)
        assertNear(0.0, EqResponse.magnitudeDb(hs, 48_000, 20.0), 0.05)
        assertNear(5.0, EqResponse.magnitudeDb(hs, 48_000, 1000.0), 0.05)
        assertNear(10.0, EqResponse.magnitudeDb(hs, 48_000, 20_000.0), 0.05)
        val cut = Biquad.design(EqFilterType.LOW_SHELF, 96_000, 200.0, -8.0, 0.707)
        assertNear(-8.0, EqResponse.magnitudeDb(cut, 96_000, 20.0), 0.1)
    }

    @Test fun lowAndHighPass() {
        val lp = Biquad.design(EqFilterType.LOW_PASS, 48_000, 1000.0, 0.0, 0.707)
        assertNear(0.0, EqResponse.magnitudeDb(lp, 48_000, 30.0), 0.05)
        assertNear(-3.0, EqResponse.magnitudeDb(lp, 48_000, 1000.0), 0.1)
        val hp = Biquad.design(EqFilterType.HIGH_PASS, 48_000, 1000.0, 0.0, 0.707)
        assertNear(0.0, EqResponse.magnitudeDb(hp, 48_000, 15_000.0), 0.3)
        assertNear(-3.0, EqResponse.magnitudeDb(hp, 48_000, 1000.0), 0.1)
    }

    @Test fun designsAreStableAcrossParameterSpace() {
        for (type in EqFilterType.entries) for (fs in listOf(8_000, 44_100, 48_000, 192_000))
            for (fc in listOf(10.0, 60.0, 1000.0, 9000.0, 20_000.0, 30_000.0))
                for (g in listOf(-20.0, -6.0, 0.0, 6.0, 20.0)) for (q in listOf(0.1, 0.707, 4.0, 20.0)) {
                    val c = Biquad.design(type, fs, fc, g, q)
                    assertTrue(Biquad.isStable(c), "$type fs=$fs fc=$fc g=$g q=$q unstable")
                }
    }

    @Test fun processingSineMatchesResponse() {
        val fs = 48_000
        val c = Biquad.design(EqFilterType.PEAK, fs, 1000.0, 6.0, 1.0)
        val s = BiquadState(c)
        var peak = 0f
        for (n in 0 until fs) {
            val y = s.process(sin(2.0 * PI * 1000.0 * n / fs).toFloat())
            if (n > fs / 2 && abs(y) > peak) peak = abs(y)
        }
        // 6 dB = x1.995
        assertNear(1.995, peak.toDouble(), 0.02)
    }

    @Test fun bufferProcessingMatchesPerSample() {
        val c = Biquad.design(EqFilterType.HIGH_SHELF, 44_100, 4000.0, 5.0, 0.707)
        val input = FloatArray(256) { sin(it * 0.3).toFloat() }
        val a = input.copyOf()
        BiquadState(c).process(a)
        val s = BiquadState(c)
        val b = FloatArray(256) { s.process(input[it]) }
        assertTrue(a.contentEquals(b))
        s.reset()
        assertEquals(b[0], s.process(input[0]))
    }

    @Test fun autoPreamp() {
        assertEquals(0.0, EqResponse.autoPreampDb(emptyList()))
        val boost = listOf(EqFilter(EqFilterType.PEAK, 1000.0, 6.0, 1.0))
        assertNear(-6.0, EqResponse.autoPreampDb(boost), 0.1)
        val cut = listOf(EqFilter(EqFilterType.PEAK, 1000.0, -6.0, 1.0))
        assertEquals(0.0, EqResponse.autoPreampDb(cut))
    }

    @Test fun logGridIsLogSpaced() {
        val g = EqResponse.logGrid(3, 20.0, 20_000.0)
        assertNear(20.0, g[0], 1e-9)
        assertNear(632.455532, g[1], 1e-3)
        assertNear(20_000.0, g[2], 1e-6)
        val r = EqResponse.responseDb(listOf(EqFilter(EqFilterType.PEAK, 1000.0, 6.0, 1.0)), 48_000, doubleArrayOf(1000.0), -2.0)
        assertNear(4.0, r[0], 0.05)
    }
}

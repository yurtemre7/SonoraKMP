package de.yurtemre.sonora.shared.audio

import de.yurtemre.sonora.shared.model.ReplayGainInfo
import de.yurtemre.sonora.shared.model.ReplayGainMode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GainMathTest {
    @Test fun dbConversions() {
        assertEquals(1.0, GainMath.dbToLinear(0.0), 1e-12)
        assertEquals(0.5012, GainMath.dbToLinear(-6.0), 1e-4)
        assertEquals(1.9953, GainMath.dbToLinear(6.0), 1e-4)
        assertEquals(-6.0, GainMath.linearToDb(GainMath.dbToLinear(-6.0)), 1e-9)
    }

    @Test fun preampIsClamped() {
        assertEquals(12.0, GainMath.clampPreampDb(40.0), 0.0)
        assertEquals(-12.0, GainMath.clampPreampDb(-40.0), 0.0)
        assertEquals(0.0, GainMath.clampPreampDb(Double.NaN), 0.0)
        assertEquals(3.5, GainMath.clampPreampDb(3.5), 0.0)
    }

    @Test fun composeMultipliesReplayGainAndPreamp() {
        val g = GainMath.compose(0.5, 6.0)
        assertEquals(0.5f * 1.9953f, g.linear, 1e-3f)
        assertEquals(1f, GainMath.compose(1.0, 0.0).linear, 1e-6f)
    }

    @Test fun composeIgnoresInvalidReplayGainAndCapsGain() {
        assertEquals(1f, GainMath.compose(Double.NaN, 0.0).linear, 0f)
        assertEquals(1f, GainMath.compose(-2.0, 0.0).linear, 0f)
        assertEquals(GainMath.MAX_LINEAR, GainMath.compose(1000.0, 0.0).linear, 0f)
    }

    @Test fun composeFromTagsUsesModeAndPeakGuard() {
        val info = ReplayGainInfo(trackGain = -6.0, trackPeak = 1.0)
        assertEquals(0.5012f, GainMath.compose(info, ReplayGainMode.Track, 0.0).linear, 1e-3f)
        assertEquals(1f, GainMath.compose(info, ReplayGainMode.Off, 0.0).linear, 0f)
        assertEquals(1f, GainMath.compose(null, ReplayGainMode.Track, 0.0).linear, 0f)
        // +6 dB on a full-scale peak: the RG peak guard caps it at 1.0, preamp then adds its own gain.
        val loud = ReplayGainInfo(trackGain = 6.0, trackPeak = 1.0)
        assertEquals(1f, GainMath.compose(loud, ReplayGainMode.Track, 0.0).linear, 1e-4f)
    }

    @Test fun needsLimiterOnlyAboveZeroDb() {
        assertFalse(Gain.NEUTRAL.needsLimiter)
        assertFalse(Gain(0.7f).needsLimiter)
        assertTrue(Gain(1.01f).needsLimiter)
    }

    @Test fun limiterPassesBelowKnee() {
        for (x in listOf(0f, 0.1f, -0.5f, GainMath.KNEE, -GainMath.KNEE)) assertEquals(x, GainMath.softLimit(x), 0f)
    }

    @Test fun limiterIsContinuousAtKnee() {
        val k = GainMath.KNEE
        assertEquals(k, GainMath.softLimit(k + 1e-4f), 1e-3f)
        // Slope close to 1 right above the knee.
        val slope = (GainMath.softLimit(k + 2e-3f) - GainMath.softLimit(k + 1e-3f)) / 1e-3f
        assertEquals(1f, slope, 0.02f)
    }

    @Test fun limiterNeverExceedsFullScaleAndIsMonotonic() {
        var prev = -1f
        var x = 0f
        while (x <= 20f) {
            val y = GainMath.softLimit(x)
            assertTrue(y <= 1f, "x=$x y=$y")
            assertTrue(y >= prev, "not monotonic at $x")
            prev = y
            x += 0.01f
        }
        assertTrue(GainMath.softLimit(8f) > 0.999f)
    }

    @Test fun limiterIsOddSymmetric() {
        for (x in listOf(0.95f, 1.2f, 3f)) assertEquals(-GainMath.softLimit(x), GainMath.softLimit(-x), 0f)
    }

    @Test fun applyLimitsOnlyWhenAsked() {
        assertEquals(1.6f, GainMath.apply(0.8f, 2f, limit = false), 1e-6f)
        val limited = GainMath.apply(0.8f, 2f, limit = true)
        assertTrue(limited < 1f && limited > GainMath.KNEE)
        assertEquals(0.4f, GainMath.apply(0.8f, 0.5f, limit = true), 1e-6f)
        assertTrue(abs(GainMath.apply(-0.8f, 2f, limit = true) + limited) < 1e-6f)
    }
}

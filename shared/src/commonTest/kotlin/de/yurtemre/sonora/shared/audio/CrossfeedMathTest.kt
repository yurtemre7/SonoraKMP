package de.yurtemre.sonora.shared.audio

import de.yurtemre.sonora.shared.model.CrossfeedStrength
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CrossfeedMathTest {
    private val rate = 48_000

    @Test
    fun offHasNoParamsAndStrengthsIncrease() {
        assertNull(CrossfeedMath.params(CrossfeedStrength.Off))
        val g = listOf(CrossfeedStrength.Low, CrossfeedStrength.Medium, CrossfeedStrength.High)
            .map { CrossfeedMath.params(it)!!.feedGain }
        assertTrue(g[0] < g[1] && g[1] < g[2])
    }

    @Test
    fun alphaIsInUnitRange() {
        val a = CrossfeedMath.alpha(700.0, rate)
        assertTrue(a > 0.0 && a < 1.0)
    }

    /** Steady-state amplitude of a sine on the left only, measured on [side] (0 left, 1 right). */
    private fun amp(strength: CrossfeedStrength, hz: Double, mono: Boolean, side: Int): Double {
        val f = CrossfeedFilter(strength, rate)
        val out = FloatArray(2)
        var peak = 0.0
        val n = rate
        for (i in 0 until n) {
            val x = sin(2 * PI * hz * i / rate).toFloat()
            f.process(x, if (mono) x else 0f, out)
            if (i > n / 2) peak = maxOf(peak, abs(out[side].toDouble()))
        }
        return peak
    }

    @Test
    fun monoBassKeepsItsLevel() {
        for (s in listOf(CrossfeedStrength.Low, CrossfeedStrength.Medium, CrossfeedStrength.High)) {
            assertEquals(1.0, amp(s, 40.0, mono = true, side = 0), 0.02)
        }
    }

    @Test
    fun hardPannedBassLeaksToTheOtherEarMoreAtHighStrength() {
        val low = amp(CrossfeedStrength.Low, 100.0, mono = false, side = 1)
        val high = amp(CrossfeedStrength.High, 100.0, mono = false, side = 1)
        assertTrue(low > 0.1, "low=$low")
        assertTrue(high > low)
    }

    @Test
    fun hardPannedTrebleBarelyLeaks() {
        assertTrue(amp(CrossfeedStrength.High, 10_000.0, mono = false, side = 1) < 0.05)
    }

    @Test
    fun resetClearsState() {
        val f = CrossfeedFilter(CrossfeedStrength.Medium, rate)
        val out = FloatArray(2)
        repeat(200) { f.process(1f, 1f, out) }
        f.reset()
        f.process(0f, 0f, out)
        assertEquals(0f, out[0])
        assertEquals(0f, out[1])
    }
}

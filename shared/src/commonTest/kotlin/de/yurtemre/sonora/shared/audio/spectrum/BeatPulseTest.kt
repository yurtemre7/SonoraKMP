package de.yurtemre.sonora.shared.audio.spectrum

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BeatPulseTest {
    private val rate = 44_100

    /** Seconds at which a beat started, for [seconds] of [sound] seen at 60 frames a second. */
    private fun beats(seconds: Int, sound: (Double) -> Double): List<Double> {
        val analyzer = SpectrumAnalyzer(rate)
        val pulse = BeatPulse()
        val starts = ArrayList<Double>()
        var nextFrame = 0.0
        for (i in 0 until seconds * rate) {
            val t = i.toDouble() / rate
            analyzer.feed(sound(t).toFloat())
            if (t >= nextFrame) {
                if (pulse.update(analyzer.bands, 1000f / 60)) starts += t
                nextFrame += 1.0 / 60
            }
        }
        return starts
    }

    private fun kick(t: Double, bpm: Double): Double {
        val since = t % (60 / bpm)
        return 0.7 * exp(-since * 18) * sin(2 * PI * 55 * since)
    }

    @Test fun everyKickOfAHouseBeatIsMetWithinAFrameOrTwo() {
        val noise = Random(1)
        val period = 60.0 / 128
        // Over a bass line and noise, as in a full mix.
        val starts = beats(10) { kick(it, 128.0) + 0.08 * sin(2 * PI * 82 * it) + 0.05 * (noise.nextDouble() - 0.5) }.filter { it > 1 }
        assertEquals(9 / period, starts.size.toDouble(), 1.5)
        for (s in starts) {
            val late = (s + 0.02) % period - 0.02
            assertTrue(late in -0.02..0.07, "$late s after the kick")
        }
    }

    @Test fun neverMoreThanThreeASecond() {
        for (bpm in listOf(174.0, 220.0, 300.0, 600.0)) {
            val starts = beats(8) { kick(it, bpm) }
            starts.zipWithNext { a, b -> assertTrue(b - a > 0.33, "$bpm BPM: ${b - a} s") }
        }
    }

    @Test fun aHumAndSilenceHaveNoBeat() {
        assertEquals(emptyList(), beats(5) { 0.4 * sin(2 * PI * 60 * it) }.filter { it > 0.5 })
        assertEquals(emptyList(), beats(2) { 0.0 })
    }

    @Test fun comesToRestWhenNothingIsHeard() {
        val pulse = BeatPulse()
        val loud = FloatArray(32) { 0.9f }
        pulse.update(FloatArray(32), 16f)
        assertTrue(pulse.update(loud, 16f))
        repeat(3) { pulse.update(loud, 16f) }
        assertTrue(pulse.beat > 0.5f)
        repeat(250) { pulse.update(null, 16f) }
        assertTrue(pulse.isAtRest)
        assertTrue(abs(pulse.bass) == 0f)
    }
}

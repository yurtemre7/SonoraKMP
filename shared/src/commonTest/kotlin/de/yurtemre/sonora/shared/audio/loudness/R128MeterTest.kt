package de.yurtemre.sonora.shared.audio.loudness

import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class R128MeterTest {
    private fun db(x: Double) = 10.0.pow(x / 20.0)

    /** Planar sine segment, same on every channel; [startFrame] keeps phase continuous. */
    private fun sine(rate: Int, seconds: Double, dbfs: Double, channels: Int = 2, freq: Double = 1000.0, startFrame: Int = 0): Array<FloatArray> {
        val n = (seconds * rate).toInt()
        val amp = db(dbfs)
        val ch = FloatArray(n) { (amp * sin(2.0 * PI * freq * (startFrame + it) / rate)).toFloat() }
        return Array(channels) { ch }
    }

    private fun measure(rate: Int, vararg parts: Array<FloatArray>): R128Result {
        val m = R128Meter(rate, parts[0].size)
        for (p in parts) m.process(p)
        return m.result()
    }

    @Test fun stereoSineAtMinus23IsMinus23Lufs() {
        assertEquals(-23.0, measure(48_000, sine(48_000, 20.0, -23.0)).lufs, 0.1)
    }

    @Test fun stereoSineAtMinus33IsMinus33Lufs() {
        assertEquals(-33.0, measure(48_000, sine(48_000, 20.0, -33.0)).lufs, 0.1)
    }

    @Test fun samplePeakIsReported() {
        assertEquals(db(-23.0), measure(48_000, sine(48_000, 5.0, -23.0)).samplePeak, 1e-3)
    }

    @Test fun silenceIsNegativeInfinity() {
        val r = measure(48_000, Array(2) { FloatArray(48_000 * 3) })
        assertEquals(Double.NEGATIVE_INFINITY, r.lufs)
        assertEquals(0, r.gatedBlocks)
        assertEquals(0.0, r.samplePeak)
        assertNull(R128Meter.replayGainDb(r.lufs))
    }

    @Test fun shorterThanOneBlockHasNoLoudness() {
        assertEquals(Double.NEGATIVE_INFINITY, measure(48_000, sine(48_000, 0.3, -20.0)).lufs)
    }

    @Test fun quietSectionIsRemovedByRelativeGate() {
        // 10 s at -20 LUFS then 10 s at -50 (above the absolute gate, more than 10 LU below the loud part).
        val loud = sine(48_000, 10.0, -20.0)
        val quiet = sine(48_000, 10.0, -50.0, startFrame = 480_000)
        val gated = measure(48_000, loud, quiet)
        assertEquals(-20.0, gated.lufs, 0.1)
        assertTrue(gated.gatedBlocks in 90..100, "gatedBlocks=${gated.gatedBlocks}")
    }

    @Test fun sectionBelowAbsoluteGateIsIgnored() {
        val r = measure(48_000, sine(48_000, 10.0, -23.0), sine(48_000, 10.0, -80.0, startFrame = 480_000))
        assertEquals(-23.0, r.lufs, 0.1)
    }

    @Test fun closeLevelsAreAveragedInEnergy() {
        // Sections 6 LU apart both survive the -10 LU gate.
        val r = measure(48_000, sine(48_000, 10.0, -20.0), sine(48_000, 10.0, -26.0, startFrame = 480_000))
        val expected = 10.0 * log10((10.0.pow(-2.0) + 10.0.pow(-2.6)) / 2.0)
        assertEquals(expected, r.lufs, 0.15)
    }

    @Test fun sampleRateIndependent() {
        val ref = measure(48_000, sine(48_000, 20.0, -23.0)).lufs
        for (rate in intArrayOf(8_000, 44_100, 96_000, 192_000)) {
            assertEquals(ref, measure(rate, sine(rate, 20.0, -23.0)).lufs, 0.1, "rate $rate")
        }
    }

    @Test fun streamingEqualsOneShot() {
        val full = sine(44_100, 12.0, -27.0)
        val oneShot = measure(44_100, full)
        val m = R128Meter(44_100, 2)
        var pos = 0
        val sizes = intArrayOf(1, 777, 4410, 1000, 33_333)
        var i = 0
        while (pos < full[0].size) {
            val n = minOf(sizes[i++ % sizes.size], full[0].size - pos)
            m.process(Array(2) { full[it].copyOfRange(pos, pos + n) })
            pos += n
        }
        val streamed = m.result()
        assertEquals(oneShot.lufs, streamed.lufs, 1e-9)
        assertEquals(oneShot.gatedBlocks, streamed.gatedBlocks)
        assertEquals(oneShot.samplePeak, streamed.samplePeak, 0.0)
    }

    @Test fun resultIsNonDestructive() {
        val m = R128Meter(48_000, 2)
        m.process(sine(48_000, 5.0, -23.0))
        val a = m.result()
        assertEquals(a, m.result())
        m.process(sine(48_000, 5.0, -23.0, startFrame = 240_000))
        assertTrue(m.result().gatedBlocks > a.gatedBlocks)
    }

    @Test fun surroundWeightsAndLfeIgnored() {
        val n = 240_000
        val tone = sine(48_000, 5.0, -23.0, 1)[0]

        fun only(index: Int): R128Result {
            val m = R128Meter(48_000, 6)
            m.process(Array(6) { if (it == index) tone else FloatArray(n) })
            return m.result()
        }
        assertEquals(Double.NEGATIVE_INFINITY, only(3).lufs)
        assertEquals(10.0 * log10(1.41), only(4).lufs - only(0).lufs, 0.01)
    }

    @Test fun monoIsThreeDbBelowIdenticalStereo() {
        val mono = measure(48_000, sine(48_000, 10.0, -23.0, channels = 1)).lufs
        val stereo = measure(48_000, sine(48_000, 10.0, -23.0, channels = 2)).lufs
        assertEquals(10.0 * log10(2.0), stereo - mono, 0.01)
    }

    @Test fun albumLufsIsBlockWeightedEnergyMean() {
        val a = measure(48_000, sine(48_000, 20.0, -20.0))
        val b = measure(48_000, sine(48_000, 10.0, -26.0))
        val album = R128Meter.albumLufs(listOf(a, b))
        val expected = 10.0 * log10(
            (a.gatedBlocks * 10.0.pow(a.lufs / 10.0) + b.gatedBlocks * 10.0.pow(b.lufs / 10.0)) / (a.gatedBlocks + b.gatedBlocks),
        )
        assertEquals(expected, album, 0.01)
        assertTrue(album < a.lufs && album > b.lufs)
        assertEquals(a.lufs, R128Meter.albumLufs(listOf(a)), 1e-9)
        assertEquals(Double.NEGATIVE_INFINITY, R128Meter.albumLufs(emptyList()))
        assertEquals(maxOf(a.samplePeak, b.samplePeak), R128Meter.albumPeak(listOf(a, b)))
    }

    @Test fun replayGainMapping() {
        assertEquals(5.0, assertNotNull(R128Meter.replayGainDb(-23.0)), 1e-12)
        assertEquals(-4.0, assertNotNull(R128Meter.replayGainDb(-14.0)), 1e-12)
        assertNull(R128Meter.replayGainDb(Double.NEGATIVE_INFINITY))
    }
}

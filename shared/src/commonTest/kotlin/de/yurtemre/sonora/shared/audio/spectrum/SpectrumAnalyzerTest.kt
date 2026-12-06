package de.yurtemre.sonora.shared.audio.spectrum

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SpectrumAnalyzerTest {
    private val rate = 44_100

    /** Feeds [seconds] of a sine (or silence for amplitude 0) and returns a copy of the last frame. */
    private fun run(analyzer: SpectrumAnalyzer, hz: Float, amplitude: Float, seconds: Float = 0.5f): FloatArray {
        var last = FloatArray(analyzer.bandCount)
        val n = (analyzer.sampleRate * seconds).toInt()
        for (i in 0 until n) {
            val s = (amplitude * sin(2.0 * PI * hz * i / analyzer.sampleRate)).toFloat()
            if (analyzer.feed(s)) last = analyzer.bands.copyOf()
        }
        return last
    }

    private fun argMax(v: FloatArray): Int = v.indices.maxByOrNull { v[it] }!!

    @Test
    fun fftOfSineLandsOnItsBin() {
        val n = 256
        val fft = Fft(n)
        val re = FloatArray(n) { sin(2.0 * PI * 20 * it / n).toFloat() }
        val im = FloatArray(n)
        fft.transform(re, im)
        val mags = FloatArray(n / 2) { re[it] * re[it] + im[it] * im[it] }
        assertEquals(20, argMax(mags))
        assertEquals(n / 2f, kotlin.math.sqrt(mags[20]), 0.01f) // amplitude 1 -> |X| = N/2
    }

    @Test
    fun fftSizeMustBePowerOfTwo() {
        assertFailsWith<IllegalArgumentException> { Fft(1000) }
    }

    @Test
    fun sinePeakLandsInTheRightBand() {
        for (hz in listOf(500f, 1000f, 3000f, 5000f, 12_000f)) {
            val a = SpectrumAnalyzer(rate)
            val bands = run(a, hz, 0.5f)
            assertEquals(a.bandIndexOf(hz), argMax(bands), "peak band for $hz Hz")
        }
    }

    @Test
    fun lowSineIsWithinOneBandOfItsFrequency() {
        // Below ~150 Hz several bands share one FFT bin, so allow one band of slack.
        val a = SpectrumAnalyzer(rate)
        val bands = run(a, 100f, 0.5f)
        assertTrue(abs(argMax(bands) - a.bandIndexOf(100f)) <= 1)
    }

    @Test
    fun silenceGivesExactlyZero() {
        val a = SpectrumAnalyzer(rate)
        val bands = run(a, 1000f, 0f)
        assertTrue(bands.all { it == 0f })
    }

    @Test
    fun amplitudeScalesLevelByAboutOneTwentiethOfTheRangePerDecibel() {
        val loud = SpectrumAnalyzer(rate, tiltDbPerOctave = 0f)
        val quiet = SpectrumAnalyzer(rate, tiltDbPerOctave = 0f)
        val l = run(loud, 1000f, 0.5f)
        val q = run(quiet, 1000f, 0.05f) // 20 dB lower
        val band = loud.bandIndexOf(1000f)
        assertTrue(l[band] > q[band])
        assertEquals(20f / 66f, l[band] - q[band], 0.05f)
        assertTrue(l.all { it in 0f..1f })
    }

    @Test
    fun fullScaleSineReadsAboutOne() {
        val a = SpectrumAnalyzer(rate)
        val bands = run(a, 1000f, 1f)
        assertTrue(bands[a.bandIndexOf(1000f)] > 0.95f)
    }

    @Test
    fun levelsStayNormalisedForClippedInput() {
        val a = SpectrumAnalyzer(rate)
        val bands = run(a, 2000f, 8f)
        assertTrue(bands.all { it in 0f..1f })
    }

    @Test
    fun releaseIsSlowerThanAttack() {
        val a = SpectrumAnalyzer(rate)
        val band = a.bandIndexOf(1000f)
        var framesUp = 0
        var i = 0
        while (framesUp < 1) { // first frame after the window filled
            if (a.feed((0.5 * sin(2.0 * PI * 1000 * i++ / rate)).toFloat())) framesUp++
        }
        val firstLevel = a.bands[band]
        repeat(rate / 2) { if (a.feed((0.5 * sin(2.0 * PI * 1000 * i++ / rate)).toFloat())) Unit }
        val peak = a.bands[band]
        assertTrue(peak > firstLevel)
        // Silence: after one hop the level has fallen, but not straight to zero.
        var frames = 0
        while (frames < 1) if (a.feed(0f)) frames++
        assertTrue(a.bands[band] < peak)
        assertTrue(a.bands[band] > 0f)
    }

    @Test
    fun bandsAreLogSpacedAndCoverTheRange() {
        val a = SpectrumAnalyzer(rate)
        assertEquals(0, a.bandIndexOf(40f))
        assertEquals(a.bandCount - 1, a.bandIndexOf(15_999f))
        assertEquals(-1, a.bandIndexOf(39f))
        assertEquals(-1, a.bandIndexOf(16_000f))
        // An octave is the same number of bands anywhere in the range.
        val low = a.bandIndexOf(160f) - a.bandIndexOf(80f)
        val high = a.bandIndexOf(8000f) - a.bandIndexOf(4000f)
        assertTrue(abs(low - high) <= 1)
    }

    @Test
    fun hopKeepsFrameRateBetweenThirtyAndSixtyFps() {
        for (rate in listOf(8_000, 22_050, 32_000, 44_100, 48_000, 88_200, 96_000)) {
            val fps = rate.toFloat() / SpectrumAnalyzer.defaultHop(rate)
            assertTrue(fps in 29f..61f, "$rate Hz -> $fps fps")
        }
    }

    @Test
    fun bandsAboveNyquistStayZero() {
        val a = SpectrumAnalyzer(8_000) // Nyquist 4 kHz, the 16 kHz end of the range is unreachable
        val bands = run(a, 1000f, 0.5f)
        assertEquals(0f, bands[a.bandCount - 1])
        assertEquals(a.bandIndexOf(1000f), argMax(bands))
    }

    @Test
    fun resetClearsTheState() {
        val a = SpectrumAnalyzer(rate)
        run(a, 1000f, 0.5f)
        a.reset()
        assertTrue(a.bands.all { it == 0f })
        val bands = run(a, 1000f, 0f)
        assertTrue(bands.all { it == 0f })
    }
}

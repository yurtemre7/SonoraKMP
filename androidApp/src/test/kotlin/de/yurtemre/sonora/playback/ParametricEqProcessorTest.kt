package de.yurtemre.sonora.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import de.yurtemre.sonora.shared.audio.eq.EqFilter
import de.yurtemre.sonora.shared.audio.eq.EqFilterType
import de.yurtemre.sonora.shared.audio.eq.EqProfile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ParametricEqProcessorTest {
    private val rate = 48_000
    private val peak6 = EqProfile(0.0, listOf(EqFilter(EqFilterType.PEAK, 1000.0, 6.0, 1.0)))

    private fun configured(profile: EqProfile, channels: Int, encoding: Int, sampleRate: Int = rate): ParametricEqProcessor =
        ParametricEqProcessor().also {
            it.profile = profile
            it.configure(AudioFormat(sampleRate, channels, encoding))
            it.flush()
        }

    /** One sine of amplitude amps[c] at [hz] per channel. */
    private fun sine(hz: Double, seconds: Double, amps: DoubleArray, sampleRate: Int = rate): Array<DoubleArray> =
        Array(amps.size) { c -> DoubleArray((sampleRate * seconds).toInt()) { n -> amps[c] * sin(2 * PI * hz * n / sampleRate) } }

    private fun encode(ch: Array<DoubleArray>, encoding: Int): ByteBuffer {
        val frames = ch[0].size
        val bytes = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val b = ByteBuffer.allocateDirect(frames * ch.size * bytes).order(ByteOrder.nativeOrder())
        for (n in 0 until frames) for (c in ch.indices) {
            if (encoding == C.ENCODING_PCM_FLOAT) b.putFloat(ch[c][n].toFloat())
            else b.putShort((ch[c][n] * 32768).toInt().toShort())
        }
        b.flip()
        return b
    }

    /** Feeds [input] in 1920-byte chunks like a sink would and returns the output split per channel. */
    private fun process(p: ParametricEqProcessor, input: ByteBuffer, channels: Int, encoding: Int): Array<DoubleArray> {
        val out = ArrayList<Double>()
        val bytes = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        while (input.hasRemaining()) {
            val slice = input.duplicate().order(ByteOrder.nativeOrder())
            slice.limit(minOf(input.position() + 1920, input.limit()))
            input.position(slice.limit())
            p.queueInput(slice)
            val o = p.output
            while (o.remaining() >= bytes) {
                out += if (encoding == C.ENCODING_PCM_FLOAT) o.float.toDouble() else o.short / 32768.0
            }
        }
        return Array(channels) { c -> DoubleArray(out.size / channels) { n -> out[n * channels + c] } }
    }

    private fun rmsDb(x: DoubleArray): Double {
        val from = x.size / 2 // skip the filter's settling time
        var s = 0.0
        for (i in from until x.size) s += x[i] * x[i]
        return 10 * log10(s / (x.size - from))
    }

    private fun gainDb(inp: DoubleArray, out: DoubleArray) = rmsDb(out) - rmsDb(inp)

    @Test fun peakBoostsOneKhzByPlusSixDb() {
        for (enc in listOf(C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_16BIT)) {
            val src = sine(1000.0, 1.0, doubleArrayOf(0.1))
            val out = process(configured(peak6, 1, enc), encode(src, enc), 1, enc)
            assertEquals("encoding $enc", 6.0, gainDb(src[0], out[0]), 0.1)
        }
    }

    @Test fun peakLeavesFarFrequencyAlone() {
        val enc = C.ENCODING_PCM_FLOAT
        val src = sine(100.0, 1.0, doubleArrayOf(0.1))
        val out = process(configured(peak6, 1, enc), encode(src, enc), 1, enc)
        assertEquals(0.0, gainDb(src[0], out[0]), 0.3)
    }

    @Test fun preampAppliesLinearGain() {
        val enc = C.ENCODING_PCM_FLOAT
        val p = configured(EqProfile(-6.0, emptyList()), 1, enc)
        assertTrue(p.isActive)
        val src = sine(1000.0, 1.0, doubleArrayOf(0.1))
        val out = process(p, encode(src, enc), 1, enc)
        assertEquals(-6.0, gainDb(src[0], out[0]), 0.05)
    }

    @Test fun flatProfilePassesThroughAndActivatesMidTrack() {
        assertFalse(ParametricEqProcessor().isActive)
        val zeroGain = EqProfile(0.0, listOf(EqFilter(EqFilterType.PEAK, 1000.0, 0.0, 1.0)))
        for (enc in listOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT)) {
            for (flat in listOf(EqProfile(), zeroGain)) {
                val p = configured(flat, 2, enc)
                assertTrue(p.isActive)
                val input = encode(sine(1000.0, 0.05, doubleArrayOf(0.25, -0.5)), enc)
                val expected = ByteArray(input.remaining()).also { input.duplicate().get(it) }
                p.queueInput(input)
                val out = p.output
                val actual = ByteArray(out.remaining()).also { out.get(it) }
                assertTrue("encoding=$enc", expected.contentEquals(actual))
            }
        }
        // Toggling from flat to a boosting profile mid-track takes effect without reconfiguring the sink.
        val enc = C.ENCODING_PCM_FLOAT
        val p = configured(EqProfile(), 1, enc)
        assertTrue(p.isActive)
        val src = sine(1000.0, 1.0, doubleArrayOf(0.1))
        val flatOut = process(p, encode(src, enc), 1, enc)
        assertEquals(0.0, gainDb(src[0], flatOut[0]), 0.01)
        p.profile = peak6
        val boostedOut = process(p, encode(src, enc), 1, enc)
        assertEquals(6.0, gainDb(src[0], boostedOut[0]), 0.1)
    }

    /** The next song of a gapless album: the sink drains the processor, configures it again and flushes it. */
    private fun nextStream(p: ParametricEqProcessor, channels: Int, encoding: Int, sampleRate: Int = rate) {
        p.configure(AudioFormat(sampleRate, channels, encoding))
        p.queueEndOfStream()
        p.flush()
    }

    private val bass = EqProfile(-6.0, listOf(EqFilter(EqFilterType.LOW_SHELF, 105.0, 6.0, 0.7)))

    private fun firstHalf(x: Array<DoubleArray>) = Array(x.size) { x[it].copyOfRange(0, x[it].size / 2) }
    private fun secondHalf(x: Array<DoubleArray>) = Array(x.size) { x[it].copyOfRange(x[it].size / 2, x[it].size) }

    @Test fun aGaplessTrackChangeIsNotHeard() {
        val src = sine(55.0, 0.505, doubleArrayOf(0.5, 0.3)) // cut in the middle of a wave
        for (enc in listOf(C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_16BIT)) {
            val whole = process(configured(bass, 2, enc), encode(src, enc), 2, enc)
            val p = configured(bass, 2, enc)
            val first = process(p, encode(firstHalf(src), enc), 2, enc)
            nextStream(p, 2, enc)
            val second = process(p, encode(secondHalf(src), enc), 2, enc)
            for (c in 0..1) assertArrayEquals("encoding $enc", whole[c], first[c] + second[c], 1e-6)
        }
    }

    /** After a seek, or in another format, the old sound must not ring on. */
    @Test fun aSeekOrAnotherFormatStartsClean() {
        val enc = C.ENCODING_PCM_FLOAT
        val src = sine(55.0, 0.505, doubleArrayOf(0.5))
        val silence = Array(1) { DoubleArray(480) }
        val seek = configured(bass, 1, enc)
        process(seek, encode(firstHalf(src), enc), 1, enc)
        seek.flush()
        assertTrue(process(seek, encode(silence, enc), 1, enc)[0].all { it == 0.0 })
        val other = configured(bass, 1, enc)
        process(other, encode(firstHalf(src), enc), 1, enc)
        nextStream(other, 1, enc, sampleRate = 44_100)
        assertTrue(process(other, encode(silence, enc), 1, enc)[0].all { it == 0.0 })
    }

    @Test fun outputEncodingMatchesInput() {
        for (enc in listOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT)) {
            val p = ParametricEqProcessor().also { it.profile = peak6 }
            assertEquals(enc, p.configure(AudioFormat(rate, 2, enc)).encoding)
        }
    }

    @Test fun skipsUnsupportedEncodingInsteadOfThrowing() {
        val p = ParametricEqProcessor().also { it.profile = peak6 }
        assertEquals(AudioFormat.NOT_SET, p.configure(AudioFormat(rate, 2, C.ENCODING_PCM_24BIT)))
        assertFalse(p.isActive)
    }

    @Test fun stereoChannelsKeepIndependentState() {
        val enc = C.ENCODING_PCM_FLOAT
        // Left carries the boosted tone, right is silent: right must stay silent (no cross-channel bleed).
        val src = sine(1000.0, 1.0, doubleArrayOf(0.1, 0.0))
        val out = process(configured(peak6, 2, enc), encode(src, enc), 2, enc)
        assertEquals(6.0, gainDb(src[0], out[0]), 0.1)
        assertTrue(out[1].all { it == 0.0 })
        // Different tones per channel are each processed as if alone.
        val both = arrayOf(sine(1000.0, 1.0, doubleArrayOf(0.1))[0], sine(100.0, 1.0, doubleArrayOf(0.1))[0])
        val o2 = process(configured(peak6, 2, enc), encode(both, enc), 2, enc)
        assertEquals(6.0, gainDb(both[0], o2[0]), 0.1)
        assertEquals(0.0, gainDb(both[1], o2[1]), 0.3)
    }

    @Test fun profileSwapWhilePlayingDoesNotCrashAndTakesEffect() {
        val enc = C.ENCODING_PCM_FLOAT
        val p = configured(peak6, 2, enc)
        val src = sine(1000.0, 1.0, doubleArrayOf(0.1, 0.1))
        process(p, encode(src, enc), 2, enc)
        p.profile = EqProfile(
            0.0,
            listOf(EqFilter(EqFilterType.PEAK, 1000.0, -6.0, 1.0), EqFilter(EqFilterType.HIGH_SHELF, 8000.0, 3.0, 0.7)),
        )
        val out = process(p, encode(src, enc), 2, enc)
        assertEquals(-6.0, gainDb(src[0], out[0]), 0.3)
        p.profile = EqProfile() // flat while still configured active: passes through
        val flat = process(p, encode(src, enc), 2, enc)
        assertEquals(0.0, gainDb(src[0], flat[0]), 0.05)
        p.profile = peak6
        val again = process(p, encode(src, enc), 2, enc)
        assertEquals(6.0, gainDb(src[0], again[0]), 0.1)
    }

    @Test fun otherSampleRateRecomputesCoefficients() {
        val enc = C.ENCODING_PCM_FLOAT
        val src = sine(1000.0, 1.0, doubleArrayOf(0.1), sampleRate = 96_000)
        val out = process(configured(peak6, 1, enc, sampleRate = 96_000), encode(src, enc), 1, enc)
        assertEquals(6.0, gainDb(src[0], out[0]), 0.1)
    }

    @Test fun loudInputIsClippedNotWrapped() {
        val enc = C.ENCODING_PCM_16BIT
        val src = sine(1000.0, 0.5, doubleArrayOf(0.9))
        val out = process(configured(peak6, 1, enc), encode(src, enc), 1, enc)
        assertTrue(out[0].all { it >= -1.0 && it <= 1.0 })
        assertTrue(out[0].max() > 0.99)
    }
}

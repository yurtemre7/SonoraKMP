package de.yurtemre.sonora.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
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
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SpectrumTapProcessorTest {
    private val rate = 44_100
    private var now = 1_000_000_000L
    private val bus = SpectrumBus { now }

    private fun processor(channels: Int = 2, encoding: Int = C.ENCODING_PCM_16BIT, enabled: Boolean = true) =
        SpectrumTapProcessor(bus) { now }.also {
            bus.enabled = enabled
            it.configure(AudioFormat(rate, channels, encoding))
            it.flush()
        }

    private fun sine16(seconds: Float, hz: Float, channels: Int = 2): ByteBuffer {
        val n = (rate * seconds).toInt()
        val b = ByteBuffer.allocateDirect(n * channels * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until n) {
            val v = (0.5 * 32767 * sin(2.0 * PI * hz * i / rate)).toInt().toShort()
            repeat(channels) { b.putShort(v) }
        }
        return b.also { it.flip() }
    }

    private fun peakBand(out: FloatArray): Int = out.indices.maxByOrNull { out[it] }!!

    @Test
    fun inactiveOnlyWhenFormatUnsupported() {
        assertTrue(processor(enabled = false).isActive)
        assertTrue(processor().isActive)
        assertTrue(processor(channels = 1, encoding = C.ENCODING_PCM_FLOAT).isActive)
        assertTrue(processor(channels = 6).isActive)
        assertFalse(processor(encoding = C.ENCODING_PCM_8BIT).isActive)
        assertFalse(processor(encoding = C.ENCODING_PCM_24BIT).isActive)
    }

    @Test
    fun disabledPassesThroughBitExactAndActivatesMidTrack() {
        bus.register()
        val p = processor(enabled = false)
        val input = sine16(0.5f, 1000f)
        val expected = ByteArray(input.remaining()).also { input.duplicate().get(it) }
        p.queueInput(input)
        val out = p.output
        assertTrue(expected.contentEquals(ByteArray(out.remaining()).also { out.get(it) }))
        assertEquals(-1L, bus.sample(FloatArray(SpectrumBus.BANDS), now + 10_000_000_000L))

        // Toggling the visualizer setting on mid-track starts publishing without reconfiguring the sink.
        bus.enabled = true
        p.queueInput(sine16(0.5f, 1000f))
        val bands = FloatArray(SpectrumBus.BANDS)
        assertTrue(bus.sample(bands, now + 2_000_000_000L) >= 0)
        assertEquals(17, peakBand(bands))
    }

    @Test
    fun audioPassesThroughBitExactWithAndWithoutConsumer() {
        for (consumer in listOf(false, true)) {
            if (consumer) bus.register()
            val p = processor()
            val input = sine16(0.2f, 440f)
            val expected = ByteArray(input.remaining()).also { input.duplicate().get(it) }
            p.queueInput(input)
            assertFalse(input.hasRemaining())
            val out = p.output
            val actual = ByteArray(out.remaining()).also { out.get(it) }
            assertTrue("consumer=$consumer", expected.contentEquals(actual))
        }
    }

    @Test
    fun floatPassesThroughBitExact() {
        bus.register()
        val p = processor(channels = 1, encoding = C.ENCODING_PCM_FLOAT)
        val input = ByteBuffer.allocateDirect(4 * 3000).order(ByteOrder.nativeOrder())
        repeat(3000) { input.putFloat(0.3f * sin(it * 0.05f)) }
        input.flip()
        val expected = ByteArray(input.remaining()).also { input.duplicate().get(it) }
        p.queueInput(input)
        val out = p.output
        assertTrue(expected.contentEquals(ByteArray(out.remaining()).also { out.get(it) }))
    }

    @Test
    fun noFramesWithoutAConsumer() {
        val p = processor()
        p.queueInput(sine16(0.5f, 1000f))
        assertEquals(-1L, bus.sample(FloatArray(SpectrumBus.BANDS), now + 10_000_000_000L))
    }

    @Test
    fun consumerGetsTheBandOfTheSineOnlyOnceItIsDue() {
        bus.register()
        val p = processor()
        p.queueInput(sine16(0.5f, 1000f))
        val out = FloatArray(SpectrumBus.BANDS)
        // Everything was queued "now": the first frame needs a full 2048-sample window, so nothing is due yet.
        assertEquals(-1L, bus.sample(out, now))
        val age = bus.sample(out, now + 2_000_000_000L)
        assertTrue(age >= 0)
        assertEquals(17, peakBand(out))
        // Halfway through the half second only the frames of the first half are due, a later "now" sees the last one.
        val early = FloatArray(SpectrumBus.BANDS)
        assertTrue(bus.sample(early, now + 250_000_000L) >= 0)
        assertTrue(bus.sample(early, now + 250_000_000L) <= 250_000_000L)
    }

    /** Ten seconds of playback, the sink always half a second ahead: what is heard must stay what is drawn. */
    @Test
    fun staysInTimeAtOtherSpeeds() {
        bus.register()
        for (speed in listOf(0.5f, 1f, 2f)) {
            bus.speed = speed
            val p = processor()
            val out = FloatArray(SpectrumBus.BANDS)
            val step = 0.1f
            repeat(5) { p.queueInput(sine16(step * speed, 1000f)) }
            repeat(100) {
                now += 100_000_000L
                p.queueInput(sine16(step * speed, if (it == 89) 4000f else 1000f))
            }
            // The one high note went in 1 s ago, at the end of a queue of 0.4 to 0.5 s.
            val highBand = 23
            val heardAt = (0..20).map { now - 1_000_000_000L + it * 50_000_000L }.maxBy { bus.sample(out, it); out[highBand] }
            val ahead = (heardAt - (now - 1_000_000_000L)) / 1e9
            assertTrue("speed $speed: $ahead s", ahead in 0.35..0.7)
        }
    }

    @Test
    fun flushDropsFramesThatWereNotHeardYet() {
        bus.register()
        val p = processor()
        p.queueInput(sine16(0.5f, 1000f))
        p.flush()
        assertEquals(-1L, bus.sample(FloatArray(SpectrumBus.BANDS), now + 10_000_000_000L))
    }

    @Test
    fun silenceGivesZeroBands() {
        bus.register()
        val p = processor()
        val b = ByteBuffer.allocateDirect(rate * 4).order(ByteOrder.nativeOrder()) // 1 s of stereo 16-bit zeros
        p.queueInput(b)
        val out = FloatArray(SpectrumBus.BANDS) { 1f }
        assertTrue(bus.sample(out, now + 5_000_000_000L) >= 0)
        assertTrue(out.all { it == 0f })
    }

    @Test
    fun ringKeepsTheNewestFramesAndNeverReturnsOverwrittenOnes() {
        bus.register()
        val p = processor()
        repeat(6) { p.queueInput(sine16(0.5f, 1000f)) } // ~130 frames, more than the ring holds
        val out = FloatArray(SpectrumBus.BANDS)
        assertTrue(bus.sample(out, now + 60_000_000_000L) >= 0)
        assertEquals(17, peakBand(out))
    }
}

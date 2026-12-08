package de.yurtemre.sonora.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SonoraGainProcessorTest {
    private fun run(p: SonoraGainProcessor, input: ByteBuffer): ByteBuffer {
        p.flush() // applies the pending configuration
        p.queueInput(input)
        return p.output
    }

    private fun shortsBuf(vararg v: Short) = ByteBuffer.allocateDirect(v.size * 2).order(ByteOrder.nativeOrder())
        .also { b -> v.forEach { b.putShort(it) }; b.flip() }

    private fun floatsBuf(vararg v: Float) = ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder())
        .also { b -> v.forEach { b.putFloat(it) }; b.flip() }

    @Test fun activeOnceConfiguredEvenWhenNeutral() {
        val p = SonoraGainProcessor()
        p.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        assertTrue(p.isActive)
    }

    @Test fun inactiveBeforeConfiguration() {
        assertFalse(SonoraGainProcessor().isActive)
    }

    @Test fun outputEncodingMatchesInputWhenActive() {
        for (enc in listOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT)) {
            val p = SonoraGainProcessor().apply { gain = 0.5f }
            assertEquals(enc, p.configure(AudioFormat(44100, 2, enc)).encoding)
        }
    }

    @Test fun skipsUnsupportedEncodingInsteadOfThrowing() {
        val p = SonoraGainProcessor()
        assertEquals(AudioFormat.NOT_SET, p.configure(AudioFormat(44100, 2, C.ENCODING_PCM_24BIT)))
        assertFalse(p.isActive)
    }

    @Test fun passesThroughPcm16Unchanged() {
        val p = SonoraGainProcessor()
        p.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        val result = run(p, shortsBuf(1000, -1000, Short.MAX_VALUE, Short.MIN_VALUE))
        val got = ShortArray(4).also { result.asShortBuffer().get(it) }
        assertArrayEquals(shortArrayOf(1000, -1000, Short.MAX_VALUE, Short.MIN_VALUE), got)
    }

    @Test fun passesThroughFloatUnchanged() {
        val p = SonoraGainProcessor()
        p.configure(AudioFormat(48000, 2, C.ENCODING_PCM_FLOAT))
        val result = run(p, floatsBuf(0.25f, -0.5f, 1f, -1f))
        val got = FloatArray(4).also { result.asFloatBuffer().get(it) }
        assertArrayEquals(floatArrayOf(0.25f, -0.5f, 1f, -1f), got, 0f)
    }

    @Test fun appliesGainWhenSetAndClampsPcm16() {
        val p = SonoraGainProcessor().apply { gain = 2f }
        p.configure(AudioFormat(44100, 1, C.ENCODING_PCM_16BIT))
        val result = run(p, shortsBuf(1000, 30000, -30000))
        val got = ShortArray(3).also { result.asShortBuffer().get(it) }
        assertArrayEquals(shortArrayOf(2000, Short.MAX_VALUE, Short.MIN_VALUE), got)
    }

    @Test fun chainRegistersProcessorsInOrder() {
        val a = SonoraGainProcessor()
        val b = SonoraGainProcessor()
        val chain = AudioChain(initial = listOf(a))
        chain.register(b)
        assertEquals(listOf(a, b), chain.snapshot().toList())
        chain.unregister(a)
        assertEquals(listOf(b), chain.snapshot().toList())
    }

    @Test fun floatGainAboveZeroDbPreservesHeadroomForTailLimiter() {
        val p = SonoraGainProcessor().apply { gain = 4f }
        p.configure(AudioFormat(48000, 1, C.ENCODING_PCM_FLOAT))
        val result = run(p, floatsBuf(0.1f, 0.5f, -0.9f, 1f))
        val got = FloatArray(4).also { result.asFloatBuffer().get(it) }
        assertArrayEquals(floatArrayOf(0.4f, 2.0f, -3.6f, 4.0f), got, 1e-6f)
    }

    @Test fun pcm16GainAboveZeroDbSoftLimitsBeforeShortConversion() {
        val p = SonoraGainProcessor().apply { gain = 2f }
        p.configure(AudioFormat(48000, 1, C.ENCODING_PCM_16BIT))
        // 16384 / 32768 = 0.5 -> * 2 = 1.0 -> softLimit(1.0) ≈ 0.9762 (~31987), not hard-clipped to 32767.
        val result = run(p, shortsBuf(3277, 16384, -16384))
        val got = ShortArray(3).also { result.asShortBuffer().get(it) }
        assertEquals(6554.toShort(), got[0]) // below knee: exact 2x
        assertTrue("soft-limited positive: ${got[1]}", got[1] in 31000 until Short.MAX_VALUE)
        assertTrue("soft-limited negative: ${got[2]}", got[2] in (Short.MIN_VALUE + 1)..-31000)
    }

    @Test fun cutIsNeverLimited() {
        val p = SonoraGainProcessor().apply { gain = 0.5f }
        p.configure(AudioFormat(48000, 1, C.ENCODING_PCM_FLOAT))
        val result = run(p, floatsBuf(1f, -1f))
        val got = FloatArray(2).also { result.asFloatBuffer().get(it) }
        assertArrayEquals(floatArrayOf(0.5f, -0.5f), got, 0f)
    }

    @Test fun gainChangeRampsOverAboutFiveMilliseconds() {
        val p = SonoraGainProcessor()
        p.configure(AudioFormat(44100, 1, C.ENCODING_PCM_FLOAT))
        p.flush()
        p.gain = 0.5f
        val n = 400
        p.queueInput(floatsBuf(*FloatArray(n) { 1f }))
        val got = FloatArray(n).also { p.output.asFloatBuffer().get(it) }
        assertTrue(got[0] < 1f && got[0] > 0.99f)
        assertTrue(got[100] < 1f && got[100] > 0.5f)
        assertEquals(0.5f, got[n - 1], 1e-6f)
        for (i in 1 until n) assertTrue(got[i] <= got[i - 1] + 1e-7f)
    }

    @Test fun immediateGainChangeAppliesFromNextFrame() {
        val p = SonoraGainProcessor()
        p.configure(AudioFormat(44100, 1, C.ENCODING_PCM_FLOAT))
        p.flush()
        p.setGain(0.5f, immediate = true)
        p.queueInput(floatsBuf(1f, 1f))
        val got = FloatArray(2).also { p.output.asFloatBuffer().get(it) }
        assertArrayEquals(floatArrayOf(0.5f, 0.5f), got, 0f)
    }

    @Test fun scheduleAppliesKnownPeriodAtBoundaryAndIgnoresUnknown() {
        val schedule = GainSchedule()
        val uid = Any()
        schedule.replace(mapOf(uid to de.yurtemre.sonora.shared.audio.Gain(0.25f)))
        schedule.applyAtBoundary(Any())
        assertEquals(1f, schedule.processor.gain, 0f)
        schedule.applyAtBoundary(uid)
        assertEquals(0.25f, schedule.processor.gain, 0f)
        schedule.replace(emptyMap())
        assertEquals(null, schedule.gainFor(uid))
    }
}

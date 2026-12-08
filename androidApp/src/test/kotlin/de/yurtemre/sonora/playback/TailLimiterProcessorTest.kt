package de.yurtemre.sonora.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import de.yurtemre.sonora.shared.audio.GainMath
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
import kotlin.math.abs
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class TailLimiterProcessorTest {
    private fun run(p: TailLimiterProcessor, input: ByteBuffer): ByteBuffer {
        p.flush()
        p.queueInput(input)
        return p.output.order(ByteOrder.nativeOrder())
    }

    private fun floatsBuf(vararg v: Float) = ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder())
        .also { b -> v.forEach { b.putFloat(it) }; b.flip() }

    @Test fun inactiveBeforeConfiguration() {
        assertFalse(TailLimiterProcessor().isActive)
    }

    @Test fun activeForPcmFloatAndInactiveForPcm16() {
        val floatProc = TailLimiterProcessor()
        assertEquals(C.ENCODING_PCM_FLOAT, floatProc.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT)).encoding)
        assertTrue(floatProc.isActive)

        val pcm16Proc = TailLimiterProcessor()
        assertEquals(AudioFormat.NOT_SET, pcm16Proc.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)))
        assertFalse(pcm16Proc.isActive)
    }

    @Test fun skipsUnsupportedEncodingInsteadOfThrowing() {
        val p = TailLimiterProcessor()
        assertEquals(AudioFormat.NOT_SET, p.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_24BIT)))
        assertFalse(p.isActive)
    }

    @Test fun floatWithShouldLimitFalsePassesThroughBitIdenticalEvenAboveKnee() {
        val p = TailLimiterProcessor(shouldLimit = { false })
        p.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        val samples = floatArrayOf(0f, 0.5f, 0.95f, -0.95f, 1.0f, -1.0f)
        val result = run(p, floatsBuf(*samples))
        val got = FloatArray(samples.size).also { result.asFloatBuffer().get(it) }
        assertArrayEquals(samples, got, 0f)
    }

    @Test fun floatBelowKneePassesThroughBitIdenticalWhenLimiting() {
        val p = TailLimiterProcessor(shouldLimit = { true })
        p.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        val samples = floatArrayOf(0f, 0.25f, -0.5f, GainMath.KNEE, -GainMath.KNEE)
        val result = run(p, floatsBuf(*samples))
        val got = FloatArray(samples.size).also { result.asFloatBuffer().get(it) }
        assertArrayEquals(samples, got, 0f)
    }

    @Test fun floatAboveKneeIsSoftLimitedBelowFullScale() {
        val p = TailLimiterProcessor(shouldLimit = { true })
        p.configure(AudioFormat(48_000, 1, C.ENCODING_PCM_FLOAT))
        val result = run(p, floatsBuf(0.4f, 1.5f, -1.5f, 4.0f, -4.0f))
        val got = FloatArray(5).also { result.asFloatBuffer().get(it) }
        assertEquals(0.4f, got[0], 0f)
        assertTrue(got[1] > GainMath.KNEE && got[1] <= 1f)
        assertEquals(-got[1], got[2], 1e-6f)
        assertTrue(got[3] > got[1] && got[3] <= 1f)
        assertEquals(-got[3], got[4], 1e-6f)
    }

    @Test fun floatChainProtectsGainAndEqBoostPeaksAtTail() {
        val fmt = AudioFormat(48_000, 1, C.ENCODING_PCM_FLOAT)
        val gain = SonoraGainProcessor().apply { setGain(2f, immediate = true) }
        val eq = ParametricEqProcessor().apply {
            profile = EqProfile(0.0, listOf(EqFilter(EqFilterType.PEAK, 1000.0, 6.0, 1.0)))
        }
        val limiter = TailLimiterProcessor(shouldLimit = { gain.gain > 1f || !eq.profile.isFlat })
        for (p in listOf(gain, eq, limiter)) {
            p.configure(fmt)
            p.flush()
        }
        val n = 4800
        val input = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until n) input.putFloat((0.8 * sin(2 * PI * 1000.0 * i / 48_000)).toFloat())
        input.flip()

        gain.queueInput(input)
        eq.queueInput(gain.output)
        limiter.queueInput(eq.output)

        val out = limiter.output.order(ByteOrder.nativeOrder())
        var maxPeak = 0f
        while (out.remaining() >= 4) maxPeak = maxOf(maxPeak, abs(out.float))
        assertTrue("maxPeak=$maxPeak", maxPeak > GainMath.KNEE && maxPeak <= 1f)
    }
}

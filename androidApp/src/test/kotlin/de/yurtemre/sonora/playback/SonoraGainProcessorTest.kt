package de.yurtemre.sonora.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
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

    @Test fun inactiveWhenNeutral() {
        val p = SonoraGainProcessor()
        p.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        assertFalse(p.isActive)
    }

    @Test fun activeOnlyWhenGainNotNeutral() {
        val p = SonoraGainProcessor().apply { gain = 0.5f }
        p.configure(AudioFormat(44100, 2, C.ENCODING_PCM_FLOAT))
        assertTrue(p.isActive)
    }

    @Test fun outputEncodingMatchesInputWhenActive() {
        for (enc in listOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT)) {
            val p = SonoraGainProcessor().apply { gain = 0.5f }
            assertEquals(enc, p.configure(AudioFormat(44100, 2, enc)).encoding)
        }
    }

    @Test fun rejectsUnsupportedEncoding() {
        val p = SonoraGainProcessor()
        try {
            p.configure(AudioFormat(44100, 2, C.ENCODING_PCM_24BIT))
            throw AssertionError("expected UnhandledAudioFormatException")
        } catch (_: UnhandledAudioFormatException) {
        }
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
        val chain = AudioChain(listOf(a))
        chain.register(b)
        assertEquals(listOf(a, b), chain.snapshot().toList())
        chain.unregister(a)
        assertEquals(listOf(b), chain.snapshot().toList())
    }
}

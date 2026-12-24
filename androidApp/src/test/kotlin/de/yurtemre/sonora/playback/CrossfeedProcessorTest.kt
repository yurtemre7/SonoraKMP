package de.yurtemre.sonora.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import de.yurtemre.sonora.shared.model.CrossfeedStrength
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
class CrossfeedProcessorTest {
    private fun configured(strength: CrossfeedStrength, channels: Int, encoding: Int): CrossfeedProcessor =
        CrossfeedProcessor().also {
            it.strength = strength
            it.configure(AudioFormat(48_000, channels, encoding))
            it.flush()
        }

    private fun floats(vararg v: Float): ByteBuffer =
        ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).also { b -> v.forEach(b::putFloat); b.flip() }

    private fun shorts(vararg v: Short): ByteBuffer =
        ByteBuffer.allocateDirect(v.size * 2).order(ByteOrder.nativeOrder()).also { b -> v.forEach(b::putShort); b.flip() }

    @Test
    fun inactiveWhenNotStereoAndActiveWhenOffForStereo() {
        assertFalse(CrossfeedProcessor().isActive)
        assertTrue(configured(CrossfeedStrength.Off, 2, C.ENCODING_PCM_FLOAT).isActive)
        assertTrue(configured(CrossfeedStrength.Off, 2, C.ENCODING_PCM_16BIT).isActive)
        assertFalse(configured(CrossfeedStrength.Medium, 1, C.ENCODING_PCM_FLOAT).isActive)
        assertFalse(configured(CrossfeedStrength.Medium, 6, C.ENCODING_PCM_16BIT).isActive)
        assertTrue(configured(CrossfeedStrength.Medium, 2, C.ENCODING_PCM_FLOAT).isActive)
        assertTrue(configured(CrossfeedStrength.Low, 2, C.ENCODING_PCM_16BIT).isActive)
    }

    @Test
    fun offPassesThroughBitExactAndActivatesMidTrack() {
        val p = configured(CrossfeedStrength.Off, 2, C.ENCODING_PCM_FLOAT)
        val frames = 400
        val input = floats(*FloatArray(frames * 2) { if (it % 2 == 0) 1f else 0f })
        val expected = ByteArray(input.remaining()).also { input.duplicate().get(it) }
        p.queueInput(input)
        val out = p.output
        assertTrue(expected.contentEquals(ByteArray(out.remaining()).also { out.get(it) }))

        // Enabling crossfeed mid-track takes effect without reconfiguring the sink.
        p.strength = CrossfeedStrength.High
        p.queueInput(floats(*FloatArray(frames * 2) { if (it % 2 == 0) 1f else 0f }))
        val activeOut = p.output.order(ByteOrder.nativeOrder())
        var lastL = 0f; var lastR = 0f
        while (activeOut.remaining() >= 8) { lastL = activeOut.float; lastR = activeOut.float }
        assertTrue("right=$lastR", lastR > 0.2f)
        assertTrue("left=$lastL", lastL in 0.5f..1f)
    }

    @Test
    fun floatLeaksLeftIntoRightAndKeepsEncoding() {
        val p = configured(CrossfeedStrength.High, 2, C.ENCODING_PCM_FLOAT)
        val frames = 400
        val input = floats(*FloatArray(frames * 2) { if (it % 2 == 0) 1f else 0f })
        p.queueInput(input)
        val out = p.output.order(ByteOrder.nativeOrder())
        assertEquals(frames * 8, out.remaining())
        var lastL = 0f; var lastR = 0f
        while (out.remaining() >= 8) { lastL = out.float; lastR = out.float }
        assertTrue("right=$lastR", lastR > 0.2f)
        assertTrue("left=$lastL", lastL in 0.5f..1f)
    }

    /** Bass on one side only, cut in the middle of a wave. */
    private val bass = FloatArray(4800) { if (it % 2 == 0) (0.5 * sin(2 * PI * 55 * (it / 2) / 48_000)).toFloat() else 0f }

    private fun CrossfeedProcessor.play(input: FloatArray): List<Float> {
        queueInput(floats(*input))
        val out = output.order(ByteOrder.nativeOrder())
        return List(out.remaining() / 4) { out.float }
    }

    @Test
    fun aGaplessTrackChangeIsNotHeard() {
        val whole = configured(CrossfeedStrength.Medium, 2, C.ENCODING_PCM_FLOAT).play(bass)
        val p = configured(CrossfeedStrength.Medium, 2, C.ENCODING_PCM_FLOAT)
        val first = p.play(bass.copyOfRange(0, 2000))
        p.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT)) // the sink's order for the next song
        p.queueEndOfStream()
        p.flush()
        assertEquals(whole, first + p.play(bass.copyOfRange(2000, bass.size)))
    }

    @Test
    fun aSeekOrAnotherSampleRateStartsClean() {
        val seek = configured(CrossfeedStrength.Medium, 2, C.ENCODING_PCM_FLOAT)
        seek.play(bass.copyOfRange(0, 2000))
        seek.flush()
        assertTrue(seek.play(FloatArray(200)).all { it == 0f })
        val other = configured(CrossfeedStrength.Medium, 2, C.ENCODING_PCM_FLOAT)
        other.play(bass.copyOfRange(0, 2000))
        other.configure(AudioFormat(44_100, 2, C.ENCODING_PCM_FLOAT))
        other.queueEndOfStream()
        other.flush()
        assertTrue(other.play(FloatArray(200)).all { it == 0f })
    }

    @Test
    fun sixteenBitOutputHasSameSizeAndLeaks() {
        val p = configured(CrossfeedStrength.Medium, 2, C.ENCODING_PCM_16BIT)
        val n = 400
        p.queueInput(shorts(*ShortArray(n * 2) { if (it % 2 == 0) 20000 else 0 }))
        val out = p.output.order(ByteOrder.nativeOrder())
        assertEquals(n * 4, out.remaining())
        var lastR: Short = 0
        while (out.remaining() >= 4) { out.short; lastR = out.short }
        assertTrue("right=$lastR", lastR > 2000)
    }
}

package de.yurtemre.sonora.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import de.yurtemre.sonora.shared.audio.eq.AutoEqParser
import de.yurtemre.sonora.shared.audio.eq.EqProfile
import de.yurtemre.sonora.shared.audio.eq.EqResponse
import de.yurtemre.sonora.shared.model.CrossfeedStrength
import org.junit.Assert.assertEquals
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
class AudioChainFormatsTest {
    private val boosts = AutoEqParser.parse("Preamp: -6 dB\nFilter 1: ON PK Fc 1000 Hz Gain 6.0 dB Q 1.00\n")

    private fun chain(): AudioChain {
        val gains = GainSchedule().also { it.processor.setGain(0.5f, immediate = true) }
        return AudioChain(
            gains,
            listOf(
                gains.processor,
                ParametricEqProcessor().also { it.profile = boosts },
                CrossfeedProcessor().also { it.strength = CrossfeedStrength.Medium },
                TailLimiterProcessor(),
            ),
        )
    }

    private fun bytesPerSample(encoding: Int) = when (encoding) {
        C.ENCODING_PCM_8BIT -> 1
        C.ENCODING_PCM_16BIT -> 2
        C.ENCODING_PCM_24BIT -> 3
        else -> 4
    }

    @Test fun noProcessorThrowsForAnyEncodingOrChannelCount() {
        val encodings = listOf(C.ENCODING_PCM_8BIT, C.ENCODING_PCM_16BIT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_FLOAT)
        for (encoding in encodings) for (channels in listOf(1, 2, 6)) {
            // A fresh chain per format: a processor instance is configured once per stream.
            for (p in chain().snapshot()) {
                val format = AudioFormat(48_000, channels, encoding)
                val out = p.configure(format) // must not throw UnhandledAudioFormatException
                val supported = if (p is TailLimiterProcessor) {
                    encoding == C.ENCODING_PCM_FLOAT
                } else {
                    encoding == C.ENCODING_PCM_16BIT || encoding == C.ENCODING_PCM_FLOAT
                }
                if (!supported) {
                    assertEquals("${p.javaClass.simpleName} $encoding/$channels", AudioFormat.NOT_SET, out)
                    assertTrue(!p.isActive)
                    continue
                }
                p.flush()
                if (p.isActive) {
                    val frames = 480
                    val input = ByteBuffer.allocateDirect(frames * channels * bytesPerSample(encoding))
                        .order(ByteOrder.nativeOrder())
                    while (input.hasRemaining()) {
                        if (encoding == C.ENCODING_PCM_FLOAT) input.putFloat(0.25f) else input.putShort(8_000)
                    }
                    input.flip()
                    p.queueInput(input)
                    assertTrue(p.output.hasRemaining())
                }
            }
        }
    }

    @Test fun unsupportedFormatsAreSkippedByTheWholeChain() {
        for (p in chain().snapshot()) {
            p.configure(AudioFormat(44_100, 2, C.ENCODING_PCM_24BIT))
            assertTrue(!p.isActive)
        }
    }

    @Test fun boostingProfileWithAutoPreampDoesNotExceedFullScale() {
        val profile = AutoEqParser.parseForPlayback("Filter 1: ON PK Fc 1000 Hz Gain 6.0 dB Q 1.00\n")
        assertTrue(profile.preampDb <= -5.9)
        val peak = EqResponse.responseDb(profile.effectiveFilters, 48_000, EqResponse.logGrid(2048), profile.preampDb).max()
        assertTrue("effective headroom $peak dB", peak <= 0.1)

        // Measure the true peak in float (a 16-bit output would hide overshoot by saturating) after the filter settled.
        val p: AudioProcessor = ParametricEqProcessor().also { it.profile = profile }
        p.configure(AudioFormat(48_000, 1, C.ENCODING_PCM_FLOAT))
        p.flush()
        val n = 48_000
        val input = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until n) input.putFloat(sin(2 * PI * 1000.0 * i / 48_000).toFloat()) // full scale
        input.flip()
        p.queueInput(input)
        val out = p.output.order(ByteOrder.nativeOrder())
        var max = 0f
        var i = 0
        while (out.remaining() >= 4) {
            val v = out.float
            if (i++ > 4_800) max = maxOf(max, abs(v))
        }
        assertTrue("steady-state peak $max exceeds full scale", max <= 1.02f)
    }

    @Test fun flatProfileHasNoHeadroomCost() {
        assertEquals(0.0, AutoEqParser.parseForPlayback("").preampDb, 0.0)
        assertTrue(EqProfile().isFlat)
    }
}

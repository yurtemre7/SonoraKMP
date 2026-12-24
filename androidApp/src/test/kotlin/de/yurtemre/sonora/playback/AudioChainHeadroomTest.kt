package de.yurtemre.sonora.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.util.UnstableApi
import com.google.common.collect.ImmutableList
import de.yurtemre.sonora.shared.audio.GainMath
import de.yurtemre.sonora.shared.audio.eq.EqFilter
import de.yurtemre.sonora.shared.audio.eq.EqFilterType
import de.yurtemre.sonora.shared.audio.eq.EqProfile
import org.junit.Assert.assertArrayEquals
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
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** What the whole chain makes of a song, between the 16-bit sound ExoPlayer hands in and the 16-bit sound it needs back. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class AudioChainHeadroomTest {
    private val rate = 48_000

    private fun chain(gainDb: Double, eq: EqProfile): AudioChain {
        val chain = AudioChain()
        chain.gains.processor.setGain(GainMath.dbToLinear(gainDb).toFloat(), immediate = true)
        val parametric = ParametricEqProcessor().also { it.profile = eq }
        val crossfeed = CrossfeedProcessor()
        chain.register(parametric)
        chain.register(crossfeed)
        chain.register(TailLimiterProcessor.after(chain.gains, parametric, crossfeed))
        return chain
    }

    /** Mono, one second. */
    private fun play(chain: AudioChain, input: ShortArray): ShortArray {
        val pipeline = AudioProcessingPipeline(ImmutableList.copyOf(chain.forSink()))
        assertEquals(C.ENCODING_PCM_16BIT, pipeline.configure(AudioFormat(rate, 1, C.ENCODING_PCM_16BIT)).encoding)
        pipeline.flush(StreamMetadata.DEFAULT)
        val buffer = ByteBuffer.allocateDirect(input.size * 2).order(ByteOrder.nativeOrder())
        input.forEach(buffer::putShort)
        buffer.flip()
        val out = ArrayList<Short>(input.size)
        fun collect() {
            while (true) {
                val o = pipeline.output.takeIf { it.hasRemaining() } ?: return
                while (o.hasRemaining()) out += o.short
            }
        }
        while (buffer.hasRemaining()) { pipeline.queueInput(buffer); collect() }
        pipeline.queueEndOfStream()
        collect()
        assertTrue(pipeline.isEnded)
        return out.toShortArray()
    }

    private fun sine(hz: Double, level: Double) =
        ShortArray(rate) { (32767 * level * sin(2 * PI * hz * it / rate)).roundToInt().toShort() }

    /** Everything in [out] that is not [clean], as a share of [clean]. */
    private fun distortion(clean: ShortArray, out: ShortArray): Double {
        assertEquals(clean.size, out.size)
        val error = clean.indices.sumOf { (out[it] - clean[it]).toDouble().let { d -> d * d } }
        return sqrt(error / clean.sumOf { it.toDouble() * it })
    }

    @Test fun aBoostThatTheEqTakesBackDoesNotDistort() {
        val loud = sine(1000.0, 0.95)
        for (db in listOf(3.0, 6.0, 9.0)) {
            val out = play(chain(gainDb = db, eq = EqProfile(preampDb = -db)), loud)
            assertTrue("+$db dB: ${distortion(loud, out)}", distortion(loud, out) < 0.01)
        }
    }

    @Test fun aSongIsUntouchedWhenNothingIsOn() {
        val song = ShortArray(65_536) { (it - 32_768).toShort() } // every value there is
        assertArrayEquals(song, play(chain(gainDb = 0.0, eq = EqProfile()), song))
    }

    @Test fun aBoostStaysWithinFullScale() {
        val out = play(chain(gainDb = 6.0, eq = EqProfile()), sine(1000.0, 0.95))
        assertTrue(out.maxOf { abs(it.toInt()) } in 30_000..32_768)
    }

    /** An equalizer that only turns down leaves loud parts elsewhere as they are. */
    @Test fun aCutLeavesLoudPeaksAlone() {
        val loud = sine(100.0, 0.99)
        val cut = EqProfile(0.0, listOf(EqFilter(EqFilterType.PEAK, 8000.0, -6.0, 2.0)))
        val out = play(chain(gainDb = 0.0, eq = cut), loud)
        assertEquals(loud.max().toDouble(), out.max().toDouble(), 100.0) // the limiter would take off 600
    }
}

package de.yurtemre.sonora.playback

import de.yurtemre.sonora.shared.audio.eq.AutoEqParser
import de.yurtemre.sonora.shared.model.CrossfeedStrength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class AudioChainTailTest {
    private fun mainChain(): AudioChain {
        val main = AudioChain() // gain stage first, like the shared chain
        main.register(ParametricEqProcessor().also {
            it.profile = AutoEqParser.parseForPlayback("Filter 1: ON PK Fc 1000 Hz Gain 6.0 dB Q 1.00\n")
        })
        main.register(CrossfeedProcessor().also { it.strength = CrossfeedStrength.High })
        main.register(TailLimiterProcessor())
        return main
    }

    @Test fun tailHasTheSameProcessorTypesInTheSameOrder() {
        val main = mainChain()
        val tail = AudioChain.forTail(main)
        assertEquals(main.snapshot().map { it.javaClass }, tail.snapshot().map { it.javaClass })
        assertEquals(
            listOf(
                SonoraGainProcessor::class.java,
                ParametricEqProcessor::class.java,
                CrossfeedProcessor::class.java,
                TailLimiterProcessor::class.java,
            ),
            tail.snapshot().map { it.javaClass },
        )
    }

    @Test fun tailProcessorsAreFreshInstancesWithTheSameSettings() {
        val main = mainChain()
        val tail = AudioChain.forTail(main)
        main.snapshot().zip(tail.snapshot()).forEach { (m, t) -> assertNotSame(m, t) }
        val mainEq = main.snapshot()[1] as ParametricEqProcessor
        val tailEq = tail.snapshot()[1] as ParametricEqProcessor
        assertEquals(mainEq.profile, tailEq.profile)
        assertEquals(CrossfeedStrength.High, (tail.snapshot()[2] as CrossfeedProcessor).strength)
        assertSame(tail.gains.processor, tail.snapshot()[0])
        assertNotSame(main.gains.processor, tail.gains.processor)
    }

    @Test fun tailOfAnEmptyChainStillHasAGainStage() {
        val tail = AudioChain.forTail(AudioChain(GainSchedule(), emptyList()))
        assertEquals(listOf(SonoraGainProcessor::class.java), tail.snapshot().map { it.javaClass })
    }

    @Test fun tailLimiterTracksTailProcessorsNotMainProcessors() {
        val main = AudioChain()
        main.register(ParametricEqProcessor())
        main.register(CrossfeedProcessor())
        main.register(TailLimiterProcessor(shouldLimit = { true }))
        val tail = AudioChain.forTail(main)
        val tailLimiter = tail.snapshot()[3] as TailLimiterProcessor
        tailLimiter.configure(androidx.media3.common.audio.AudioProcessor.AudioFormat(48_000, 1, androidx.media3.common.C.ENCODING_PCM_FLOAT))
        tailLimiter.flush()

        // All tail stages neutral -> bit-exact passthrough even at 0.95f.
        val buf1 = java.nio.ByteBuffer.allocateDirect(4).order(java.nio.ByteOrder.nativeOrder()).apply { putFloat(0.95f); flip() }
        tailLimiter.queueInput(buf1)
        assertEquals(0.95f, tailLimiter.output.order(java.nio.ByteOrder.nativeOrder()).float, 0f)

        // Boosting tail's own gain engages the tail limiter.
        tail.gains.processor.setGain(2f, immediate = true)
        val buf2 = java.nio.ByteBuffer.allocateDirect(4).order(java.nio.ByteOrder.nativeOrder()).apply { putFloat(1.5f); flip() }
        tailLimiter.queueInput(buf2)
        val limited = tailLimiter.output.order(java.nio.ByteOrder.nativeOrder()).float
        org.junit.Assert.assertTrue("expected soft-limited output, got $limited", limited > 0.9f && limited <= 1f)
    }
}

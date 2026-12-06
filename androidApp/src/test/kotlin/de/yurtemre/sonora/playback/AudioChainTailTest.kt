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
        return main
    }

    @Test fun tailHasTheSameProcessorTypesInTheSameOrder() {
        val main = mainChain()
        val tail = AudioChain.forTail(main)
        assertEquals(main.snapshot().map { it.javaClass }, tail.snapshot().map { it.javaClass })
        assertEquals(
            listOf(SonoraGainProcessor::class.java, ParametricEqProcessor::class.java, CrossfeedProcessor::class.java),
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
}

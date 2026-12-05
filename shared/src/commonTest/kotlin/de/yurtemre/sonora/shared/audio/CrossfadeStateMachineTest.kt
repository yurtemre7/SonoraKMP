package de.yurtemre.sonora.shared.audio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CrossfadeStateMachineTest {
    @Test fun happyPath() {
        val m = CrossfadeStateMachine()
        assertEquals(CrossfadePhase.Idle, m.phase)
        assertTrue(m.tailBuilt()); assertTrue(m.tailReady()); assertTrue(m.startFade())
        assertTrue(m.isFading)
        assertTrue(m.finish())
        assertEquals(CrossfadePhase.Idle, m.phase)
    }

    @Test fun fadeNeedsAReadyTail() {
        val m = CrossfadeStateMachine()
        assertFalse(m.startFade(), "nothing built")
        m.tailBuilt()
        assertFalse(m.startFade(), "tail still preparing")
        assertEquals(CrossfadePhase.TailPending, m.phase)
    }

    @Test fun staleStepsAreIgnored() {
        val m = CrossfadeStateMachine()
        assertFalse(m.tailReady()); assertFalse(m.finish())
        m.tailBuilt()
        assertFalse(m.tailBuilt(), "built twice")
    }

    @Test fun abortWorksFromAnywhereAndReportsCleanup() {
        val m = CrossfadeStateMachine()
        assertFalse(m.abort(), "idle: nothing to clean")
        m.tailBuilt(); m.tailReady(); m.startFade()
        assertTrue(m.abort())
        assertEquals(CrossfadePhase.Idle, m.phase)
        assertFalse(m.finish(), "late finish after abort")
    }

    @Test fun progressAndTailPosition() {
        assertEquals(0f, CrossfadeStateMachine.progress(0, 4_000))
        assertEquals(0.5f, CrossfadeStateMachine.progress(2_000, 4_000))
        assertEquals(1f, CrossfadeStateMachine.progress(9_000, 4_000))
        assertEquals(0f, CrossfadeStateMachine.progress(-5, 4_000))
        assertEquals(1f, CrossfadeStateMachine.progress(10, 0))
        assertEquals(5_000L, CrossfadeStateMachine.tailPosition(95_000, 90_000))
        assertEquals(0L, CrossfadeStateMachine.tailPosition(80_000, 90_000))
    }
}

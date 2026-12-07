package de.yurtemre.sonora.shared.audio

import de.yurtemre.sonora.shared.model.HeadsetAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HeadsetButtonsTest {
    private class FakeClock(var now: Long = 1_000L)

    @Test
    fun singlePressFinishesAfterWindow() {
        val c = ClickCounter(350)
        val clock = FakeClock()
        assertEquals(emptyList(), c.onClick(clock.now))
        assertEquals(1_350L, c.deadline)
        assertNull(c.poll(1_349))
        assertEquals(1, c.poll(1_350))
        assertNull(c.deadline)
    }

    @Test
    fun doublePressWithinWindow() {
        val c = ClickCounter(350)
        c.onClick(0); c.onClick(300)
        assertNull(c.poll(500))
        assertEquals(2, c.poll(650))
    }

    @Test
    fun tripleEndsImmediatelyAtCeiling() {
        val c = ClickCounter(350)
        c.onClick(0); c.onClick(100)
        assertEquals(listOf(3), c.onClick(200))
        assertNull(c.deadline)
        assertEquals(emptyList(), c.onClick(250)) // the fourth press starts a new burst
        assertEquals(1, c.poll(700))
    }

    @Test
    fun latePressClosesTheStaleBurstFirst() {
        val c = ClickCounter(350)
        c.onClick(0)
        assertEquals(listOf(1), c.onClick(1_000)) // timer never ran
        assertEquals(1, c.poll(2_000))
    }

    @Test
    fun resetDropsPending() {
        val c = ClickCounter(350)
        c.onClick(0); c.reset()
        assertNull(c.poll(10_000))
    }

    @Test
    fun defaultsMapLikeMedia3() {
        val d = HeadsetAction.Default
        assertTrue(HeadsetButtons.isDefault(d, d))
        assertEquals(HeadsetOutcome.PlayPause, HeadsetButtons.outcome(1, d, d))
        assertEquals(HeadsetOutcome.Next, HeadsetButtons.outcome(2, d, d))
        assertEquals(HeadsetOutcome.Previous, HeadsetButtons.outcome(3, d, d))
    }

    @Test
    fun customMappings() {
        assertEquals(HeadsetOutcome.SeekForward, HeadsetButtons.outcome(2, HeadsetAction.SeekForward, HeadsetAction.Default))
        assertEquals(HeadsetOutcome.SeekBack, HeadsetButtons.outcome(3, HeadsetAction.Default, HeadsetAction.SeekBack))
        assertEquals(HeadsetOutcome.Ignore, HeadsetButtons.outcome(2, HeadsetAction.Nothing, HeadsetAction.Default))
        assertEquals(HeadsetOutcome.Previous, HeadsetButtons.outcome(2, HeadsetAction.Previous, HeadsetAction.Next))
        assertEquals(HeadsetOutcome.Next, HeadsetButtons.outcome(3, HeadsetAction.Previous, HeadsetAction.Next))
        assertEquals(HeadsetOutcome.PlayPause, HeadsetButtons.outcome(1, HeadsetAction.Nothing, HeadsetAction.Nothing))
        assertEquals(false, HeadsetButtons.isDefault(HeadsetAction.Next, HeadsetAction.Default))
    }

    @Test
    fun storageRoundTrip() {
        HeadsetAction.entries.forEach { assertEquals(it, HeadsetAction.fromStorage(it.storageName)) }
        assertEquals(HeadsetAction.Default, HeadsetAction.fromStorage("bogus"))
    }
}

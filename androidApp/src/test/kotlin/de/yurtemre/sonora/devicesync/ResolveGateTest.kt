package de.yurtemre.sonora.devicesync

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ResolveGateTest {
    /** A manual clock: timers run when the test advances it. */
    private class Timers {
        private class Timer(val at: Long, val block: () -> Unit, var cancelled: Boolean = false)
        private val timers = ArrayList<Timer>()
        var now = 0L

        val schedule: (Long, () -> Unit) -> AutoCloseable = { delay, block ->
            val t = Timer(now + delay, block)
            timers += t
            AutoCloseable { t.cancelled = true }
        }

        fun advance(ms: Long) {
            now += ms
            timers.filter { !it.cancelled && it.at <= now }.also { timers.removeAll(it) }.forEach { it.block() }
        }
    }

    private val timers = Timers()
    private val gate = ResolveGate(maxHoldMs = 4_000, schedule = timers.schedule)

    @Test fun oneTurnAtATimeInTheOrderOfArrival() {
        val order = ArrayList<String>()
        val jam = gate.acquire { order += "jam" }
        val sync = gate.acquire { order += "sync" }
        val jam2 = gate.acquire { order += "jam2" }
        assertEquals(listOf("jam"), order)
        jam.close()
        assertEquals(listOf("jam", "sync"), order)
        sync.close()
        assertEquals(listOf("jam", "sync", "jam2"), order)
        jam2.close()
    }

    @Test fun aTurnThatIsNeverGivenBackIsTakenBackAfterTheHoldLimit() {
        var second = false
        gate.acquire { }
        gate.acquire { second = true }
        timers.advance(3_900)
        assertFalse(second)
        timers.advance(200)
        assertTrue(second)
    }

    @Test fun leavingTheLineWhileWaitingNeverRunsTheCallback() {
        var ran = false
        val first = gate.acquire { }
        val waiting = gate.acquire { ran = true }
        waiting.close()
        first.close()
        assertFalse(ran)
    }

    @Test fun closingTwiceGivesTheTurnBackOnlyOnce() {
        val order = ArrayList<String>()
        val a = gate.acquire { order += "a" }
        gate.acquire { order += "b" }
        gate.acquire { order += "c" }
        a.close()
        a.close()
        assertEquals(listOf("a", "b"), order)
    }

    @Test fun aCallbackThatThrowsGivesTheTurnBack() {
        var next = false
        gate.acquire { throw IllegalStateException("boom") }
        gate.acquire { next = true }
        assertTrue(next)
    }

    @Test fun aTurnGivenBackCancelsItsWatchdog() {
        var second = false
        val a = gate.acquire { }
        a.close()
        gate.acquire { second = true }
        assertTrue(second)
        timers.advance(3_000) // the first turn's watchdog was cancelled and must not take the second one's turn
        var third = false
        gate.acquire { third = true }
        assertFalse(third) // the second still holds (until its own watchdog at 4 s after it started)
    }
}

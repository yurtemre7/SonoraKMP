package de.yurtemre.sonora.devicesync

/**
 * The app-wide turn for NSD `resolveService` (before Android 14 only one resolve may be active in the whole app).
 * Jam and device sync discovery each queue their own resolves ([ResolveQueue]); each of those asks this gate before
 * it calls the platform, so the two never collide ("already active") and neither can starve the other: waiters are
 * served first come, first served, and every queue has at most one resolve waiting. Pure logic, the timer is passed
 * in, so it is unit-tested.
 *
 * A turn that is never given back (the platform never calls back) is taken back after [maxHoldMs].
 */
internal class ResolveGate(
    private val maxHoldMs: Long,
    private val schedule: (delayMs: Long, block: () -> Unit) -> AutoCloseable,
    private val permits: Int = 1,
) {
    inner class Ticket internal constructor(internal val onGranted: (Ticket) -> Unit) : AutoCloseable {
        internal var state = WAITING
        internal var watchdog: AutoCloseable? = null

        /** Gives the turn back, or leaves the line when still waiting. Closing twice is a no-op. */
        override fun close() = release(this)
    }

    private val lock = Any()
    private val waiting = ArrayDeque<Ticket>()
    private var holding = 0

    /** Queues for a turn; [onGranted] runs (outside the gate's lock, maybe at once) when it is this ticket's turn. */
    fun acquire(onGranted: (Ticket) -> Unit): Ticket {
        val ticket = Ticket(onGranted)
        synchronized(lock) { waiting.addLast(ticket) }
        pump()
        return ticket
    }

    private fun release(ticket: Ticket) {
        var wd: AutoCloseable? = null
        var changed = false
        synchronized(lock) {
            when (ticket.state) {
                WAITING -> { waiting.remove(ticket); ticket.state = DONE; changed = true }
                HOLDING -> { holding--; ticket.state = DONE; wd = ticket.watchdog; ticket.watchdog = null; changed = true }
                else -> Unit
            }
        }
        if (!changed) return
        runCatching { wd?.close() }
        pump()
    }

    private fun pump() {
        while (true) {
            var next: Ticket? = null
            synchronized(lock) {
                if (holding < permits) {
                    next = waiting.removeFirstOrNull()
                    next?.let { it.state = HOLDING; holding++ }
                }
            }
            val ticket = next ?: return
            val wd = schedule(maxHoldMs) { ticket.close() }
            val stale = synchronized(lock) {
                if (ticket.state == HOLDING) { ticket.watchdog = wd; false } else true
            }
            if (stale) runCatching { wd.close() }
            try {
                ticket.onGranted(ticket)
            } catch (_: RuntimeException) {
                ticket.close()
            }
        }
    }

    private companion object {
        const val WAITING = 0
        const val HOLDING = 1
        const val DONE = 2
    }
}

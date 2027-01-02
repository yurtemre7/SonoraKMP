package de.yurtemre.sonora.shared.audio.loudness

/**
 * How fast the analysis of the library is (D-174), from the songs that were finished lately. Time between two runs does
 * not count. Songs come shortest first, so the time left is told from the music that is left and not from the number of songs.
 */
class ScanPace {
    /** [audioRate]: how many times faster than listening. */
    data class Speed(val songsPerMinute: Double, val audioRate: Double) {
        fun msFor(audioMs: Long): Long? = if (audioRate > 0) (audioMs / audioRate).toLong() else null
    }

    private class Done(val atMs: Long, val audioMs: Long)
    private val done = ArrayDeque<Done>()
    /** Up to here on the clock of [active] nothing counts any more. */
    private var sinceMs = 0L
    private var beforeMs = 0L
    private var startedMs: Long? = null

    private fun active(nowMs: Long) = beforeMs + (startedMs?.let { nowMs - it } ?: 0L)

    fun start(nowMs: Long) { if (startedMs == null) startedMs = nowMs }

    fun stop(nowMs: Long) {
        beforeMs = active(nowMs)
        startedMs = null
    }

    fun reset() {
        done.clear()
        sinceMs = 0L
        beforeMs = 0L
        startedMs = null
    }

    /** A song with [audioMs] of music is done. Returns the speed now, null while too little is known. */
    fun finished(nowMs: Long, audioMs: Long): Speed? {
        val now = active(nowMs)
        done += Done(now, audioMs)
        while (done.size > MIN_SONGS && done.first().atMs < now - WINDOW_MS) sinceMs = done.removeFirst().atMs
        val took = now - sinceMs
        if (done.size < MIN_SONGS || took < MIN_MS) return null
        return Speed(done.size * 60_000.0 / took, done.sumOf { it.audioMs }.toDouble() / took)
    }

    private companion object {
        const val WINDOW_MS = 2 * 60_000L
        const val MIN_SONGS = 5
        const val MIN_MS = 5_000L
    }
}

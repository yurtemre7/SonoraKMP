package de.yurtemre.sonora.shared.record

/** What record mode shows for the loaded queue: which side and track, and whether the flip card is up. */
data class RecordView(
    val side: RecordSide,
    val trackOnSide: Int,
    val tracksOnSide: Int,
    val flipPending: Boolean,
    /** Tracks on Side A: queue positions below this are Side A, the rest Side B. */
    val sideACount: Int,
)

/**
 * Follows one [RecordSession] against the playing queue. Record mode only holds while the queue is exactly the album
 * in album order (a shuffle, an edit or another song ends it), so no queue schema has to carry the sides.
 *
 * [begin] arms the session for [ARM_WINDOW_MS]: the queue still shows the old songs until the player has loaded the
 * album. Once the queue matches, a later mismatch ends record mode for good, so playing the same album normally
 * afterwards does not bring the sides back.
 *
 * Not thread-safe; the host calls it from one thread.
 */
class RecordModeTracker {
    private var session: RecordSession? = null
    private var armedUntilMs = 0L
    private var previousIndex = -1
    private var flipPending = false

    /** Result of one [onQueue] call. [flipStarted] is true exactly once per turn of the record. */
    data class Update(val view: RecordView?, val flipStarted: Boolean)

    fun begin(session: RecordSession, nowMs: Long) {
        this.session = session
        armedUntilMs = nowMs + ARM_WINDOW_MS
        previousIndex = -1
        flipPending = false
    }

    fun end() { session = null; previousIndex = -1; flipPending = false }

    fun dismissFlip() { flipPending = false }

    fun onQueue(songIds: List<Long>, currentIndex: Int, nowMs: Long): Update {
        val s = session ?: return Update(null, false)
        if (songIds != s.songIds) {
            previousIndex = -1
            flipPending = false
            if (nowMs > armedUntilMs) session = null
            return Update(null, false)
        }
        armedUntilMs = Long.MIN_VALUE // loaded: from here on a mismatch ends it
        val side = s.sideAt(currentIndex) ?: return Update(null, false)
        val flipped = s.isFlip(previousIndex, currentIndex)
        if (flipped) flipPending = true else if (currentIndex != s.sideACount) flipPending = false
        previousIndex = currentIndex
        return Update(RecordView(side, s.trackOnSide(currentIndex), s.tracksOn(side), flipPending, s.sideACount), flipped)
    }

    companion object { const val ARM_WINDOW_MS = 5_000L }
}

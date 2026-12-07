package de.yurtemre.sonora.shared.audio

import de.yurtemre.sonora.shared.model.HeadsetAction

/**
 * Counts presses of a headset button. A burst ends when no press follows within [windowMs] or when it reaches
 * [maxClicks] (triple; more presses start a new burst). Pure: the caller supplies the time and schedules a call to
 * [poll] at [deadline].
 *
 * [onClick] returns the bursts that finished because of this press (a late press first closes the stale burst).
 */
class ClickCounter(private val windowMs: Long = 350L, private val maxClicks: Int = 3) {
    private var count = 0
    private var lastMs = 0L

    /** When the pending burst ends, or null when nothing is pending. */
    val deadline: Long? get() = if (count > 0) lastMs + windowMs else null

    fun onClick(nowMs: Long): List<Int> {
        val done = mutableListOf<Int>()
        poll(nowMs)?.let { done += it }
        count++
        lastMs = nowMs
        if (count >= maxClicks) { done += count; count = 0 }
        return done
    }

    /** The finished burst's click count once the window has passed, else null. */
    fun poll(nowMs: Long): Int? {
        if (count == 0 || nowMs - lastMs < windowMs) return null
        return count.also { count = 0 }
    }

    fun reset() { count = 0 }
}

/** What the service does for a finished burst. */
enum class HeadsetOutcome { PlayPause, Next, Previous, SeekForward, SeekBack, Ignore }

object HeadsetButtons {
    const val SEEK_FORWARD_MS = 30_000L
    const val SEEK_BACK_MS = 10_000L

    /** True when both presses keep the default; the service then leaves media-button handling to Media3. */
    fun isDefault(double: HeadsetAction, triple: HeadsetAction): Boolean =
        double == HeadsetAction.Default && triple == HeadsetAction.Default

    fun outcome(clicks: Int, double: HeadsetAction, triple: HeadsetAction): HeadsetOutcome = when (clicks) {
        1 -> HeadsetOutcome.PlayPause
        2 -> of(double, HeadsetOutcome.Next)
        3 -> of(triple, HeadsetOutcome.Previous)
        else -> HeadsetOutcome.Ignore
    }

    private fun of(action: HeadsetAction, default: HeadsetOutcome): HeadsetOutcome = when (action) {
        HeadsetAction.Default -> default
        HeadsetAction.Next -> HeadsetOutcome.Next
        HeadsetAction.Previous -> HeadsetOutcome.Previous
        HeadsetAction.SeekForward -> HeadsetOutcome.SeekForward
        HeadsetAction.SeekBack -> HeadsetOutcome.SeekBack
        HeadsetAction.Nothing -> HeadsetOutcome.Ignore
    }
}

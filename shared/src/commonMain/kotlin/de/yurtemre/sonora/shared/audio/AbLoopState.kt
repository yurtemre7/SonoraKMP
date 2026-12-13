package de.yurtemre.sonora.shared.audio

/**
 * Per-song A–B section repeat state (clip-relative milliseconds, matching `Player.currentPosition`).
 *
 * When [endMs] is `null`, only point A has been marked and playback continues normally until point B is set.
 * When [isActive] is `true`, playback loops back to [startMs] whenever it reaches [endMs].
 */
data class AbLoopState(
    val songId: Long,
    val startMs: Long,
    val endMs: Long? = null,
) {
    val isActive: Boolean get() = endMs != null && endMs > startMs

    /** Normalized `(startFraction, endFraction?)` in `0f..1f` for drawing pins and highlight on the seek bar. */
    fun fractionRange(durationMs: Long): Pair<Float, Float?>? {
        if (durationMs <= 0L) return null
        val a = (startMs.toFloat() / durationMs).coerceIn(0f, 1f)
        val b = endMs?.let { (it.toFloat() / durationMs).coerceIn(0f, 1f) }
        return a to b
    }

    /** True when [positionMs] has reached or passed [endMs] and playback should seek back to [startMs]. */
    fun shouldLoopBack(positionMs: Long): Boolean {
        val end = endMs ?: return false
        return end > startMs && positionMs >= end
    }

    companion object {
        const val MIN_SPAN_MS: Long = 500L
        const val NUDGE_MS: Long = 500L

        /** Marks point A at [positionMs] for [songId], clearing any previous point B. */
        fun setPointA(songId: Long, positionMs: Long, durationMs: Long): AbLoopState {
            val max = durationMs.coerceAtLeast(0L)
            val clamped = if (max > 0L) positionMs.coerceIn(0L, max) else positionMs.coerceAtLeast(0L)
            return AbLoopState(songId = songId, startMs = clamped, endMs = null)
        }

        /**
         * Marks point B at [positionMs] relative to [current]. If [positionMs] is before `current.startMs`,
         * the two endpoints are swapped so `startMs < endMs` always holds. Returns `null` if the resulting
         * span cannot satisfy [minSpanMs] (e.g. a track shorter than [minSpanMs]).
         */
        fun setPointB(
            current: AbLoopState,
            positionMs: Long,
            durationMs: Long,
            minSpanMs: Long = MIN_SPAN_MS,
        ): AbLoopState? {
            val max = durationMs.coerceAtLeast(0L)
            val clamped = if (max > 0L) positionMs.coerceIn(0L, max) else positionMs.coerceAtLeast(0L)
            val rawStart = minOf(current.startMs, clamped)
            val rawEnd = maxOf(current.startMs, clamped)
            val end = if (rawEnd - rawStart >= minSpanMs) {
                rawEnd
            } else if (max > 0L) {
                (rawStart + minSpanMs).coerceAtMost(max)
            } else {
                rawStart + minSpanMs
            }
            if (end <= rawStart) return null
            return current.copy(startMs = rawStart, endMs = end)
        }

        /** Creates a validated active A–B loop from two arbitrary positions (e.g. two Cue Points). */
        fun fromRange(
            songId: Long,
            aMs: Long,
            bMs: Long,
            durationMs: Long,
            minSpanMs: Long = MIN_SPAN_MS,
        ): AbLoopState? {
            val max = durationMs.coerceAtLeast(0L)
            val start = minOf(aMs, bMs).coerceAtLeast(0L).let { if (max > 0L) it.coerceAtMost(max) else it }
            val end = maxOf(aMs, bMs).coerceAtLeast(0L).let { if (max > 0L) it.coerceAtMost(max) else it }
            if (end - start < minSpanMs) return null
            return AbLoopState(songId = songId, startMs = start, endMs = end)
        }

        /** Nudges point A by [deltaMs], keeping it in `0..endMs - minSpanMs` when B is set. */
        fun nudgeA(current: AbLoopState, deltaMs: Long, durationMs: Long, minSpanMs: Long = MIN_SPAN_MS): AbLoopState {
            val max = when {
                current.endMs != null -> (current.endMs - minSpanMs).coerceAtLeast(0L)
                durationMs > 0L -> durationMs
                else -> Long.MAX_VALUE
            }
            val next = (current.startMs + deltaMs).coerceIn(0L, max)
            return current.copy(startMs = next)
        }

        /** Nudges point B by [deltaMs], keeping it in `startMs + minSpanMs..durationMs`. */
        fun nudgeB(current: AbLoopState, deltaMs: Long, durationMs: Long, minSpanMs: Long = MIN_SPAN_MS): AbLoopState {
            val end = current.endMs ?: return current
            val min = current.startMs + minSpanMs
            val max = if (durationMs > 0L) durationMs.coerceAtLeast(min) else Long.MAX_VALUE
            val next = (end + deltaMs).coerceIn(min, max)
            return current.copy(endMs = next)
        }
    }
}

package de.yurtemre.sonora.shared.library.cue

/** Pure rule for skip-based start-cue suggestions (ROADMAP rank 42, PR 5c). */
object CueSuggestions {
    /** Skips within this distance of each other count as "the same offset". */
    const val WINDOW_MS = 2_000L

    /** Skips needed at one offset. */
    const val MIN_SKIPS = 3

    /** Only skips in the first 20% of the song are intro skips. */
    const val EARLY_FRACTION = 0.2

    /** Newest events considered per song (bounds the work). */
    const val MAX_EVENTS = 200

    /**
     * A start offset (file ms) when at least [MIN_SKIPS] of [skipPositionsMs] (where the song was left through "next")
     * lie within +-[WINDOW_MS] of one skip and inside the first 20% of [durationMs]; the median of that group, the
     * largest one winning. Null when nothing qualifies, the duration is unknown or the offset is under
     * [CuePoints.MIN_CLIP_MS] (that would be no cue at all).
     */
    fun suggestStart(skipPositionsMs: List<Long>, durationMs: Long): Long? {
        if (durationMs <= 0) return null
        val limit = (durationMs * EARLY_FRACTION).toLong()
        val early = skipPositionsMs.filter { it in 1..limit }.sorted()
        var best: List<Long> = emptyList()
        for (anchor in early) {
            val group = early.filter { it >= anchor - WINDOW_MS && it <= anchor + WINDOW_MS }
            if (group.size > best.size) best = group
        }
        if (best.size < MIN_SKIPS) return null
        val median = best[best.size / 2]
        return median.takeIf { it >= CuePoints.MIN_CLIP_MS && CuePoints.clipOf(CueRange(it), durationMs) != null }
    }
}

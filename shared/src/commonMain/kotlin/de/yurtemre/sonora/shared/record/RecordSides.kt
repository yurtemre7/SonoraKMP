package de.yurtemre.sonora.shared.record

import de.yurtemre.sonora.shared.model.Song

/** One face of a record. Record mode only ever has two. */
enum class RecordSide { A, B }

/**
 * Where an album splits into Side A and Side B ("Play as record").
 *
 * Side A is the first [sideACount] tracks. The cut is at a track boundary, as close to half of the total duration
 * as the boundary allows; on a tie the earlier cut wins, so Side A is the shorter face. Both sides always get at
 * least one track when there are two or more.
 */
object RecordSides {
    /**
     * Number of tracks on Side A for tracks of the given [durationsMs] (in play order).
     * - no tracks: 0; one track: 1 (Side B stays empty, there is nothing to flip);
     * - two or more: between 1 and `size - 1`, the cut whose Side A duration is nearest to half the total;
     * - when no duration is known (all zero or negative), the middle of the track list, rounding up for odd counts.
     */
    fun sideACount(durationsMs: List<Long>): Int {
        val n = durationsMs.size
        if (n <= 1) return n
        val d = durationsMs.map { it.coerceAtLeast(0L) }
        val total = d.sum()
        if (total <= 0L) return (n + 1) / 2
        var best = 1
        var bestGap = Long.MAX_VALUE
        var cum = 0L
        for (k in 1 until n) {
            cum += d[k - 1]
            // |cum - total/2| compared as |2*cum - total| to stay in integers.
            val gap = kotlin.math.abs(2 * cum - total)
            if (gap < bestGap) { bestGap = gap; best = k }
        }
        return best
    }

    /** Builds the session for [tracks] in play order. */
    fun session(tracks: List<Song>): RecordSession =
        RecordSession(tracks.map { it.id }, sideACount(tracks.map { it.durationMs }))
}

/**
 * An album laid out as a record: [songIds] in play order, the first [sideACount] of them on Side A.
 * Pure value; whether it is still the loaded queue is decided by [RecordModeTracker].
 */
class RecordSession(val songIds: List<Long>, val sideACount: Int) {
    init { require(sideACount in 0..songIds.size) { "sideACount $sideACount out of range for ${songIds.size} tracks" } }

    /** Side B has tracks, so there is something to flip to. */
    val hasTwoSides: Boolean get() = sideACount in 1 until songIds.size

    fun sideAt(index: Int): RecordSide? = when {
        index !in songIds.indices -> null
        index < sideACount -> RecordSide.A
        else -> RecordSide.B
    }

    /** 1-based track number on its own side, or 0 for an index outside the record. */
    fun trackOnSide(index: Int): Int = when (sideAt(index)) {
        RecordSide.A -> index + 1
        RecordSide.B -> index - sideACount + 1
        null -> 0
    }

    fun tracksOn(side: RecordSide): Int = if (side == RecordSide.A) sideACount else songIds.size - sideACount

    /** Moving from [previousIndex] to [newIndex] turned the record over: last track of Side A, then first of Side B. */
    fun isFlip(previousIndex: Int, newIndex: Int): Boolean =
        hasTwoSides && previousIndex == sideACount - 1 && newIndex == sideACount
}

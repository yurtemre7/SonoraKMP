package de.yurtemre.sonora.shared.library.cue

/** Where a stored cue came from: set by hand, or suggested from skip history (never clips playback). */
enum class CueSource(val storage: String) {
    User("user"),
    Suggested("suggested"),

    /** Marker: the user dismissed the suggestion at the row's start; never plays and is never suggested again. */
    Dismissed("dismissed"),
    ;

    companion object {
        fun fromStorage(value: String?): CueSource = entries.firstOrNull { it.storage == value } ?: User
    }
}

/** A start and an optional end inside a file, in file time (ms). [endMs] null = play to the end of the file. */
data class CueRange(val startMs: Long, val endMs: Long? = null)

/** Pure rules for user cue points (ROADMAP rank 42): validation, the clip they produce and edits from a position. */
object CuePoints {
    /** A clip shorter than this is rejected: it would be an accidental double tap, not a cue. */
    const val MIN_CLIP_MS = 1_000L

    /** An end this close to the end of the file is the end of the file. */
    const val END_TOLERANCE_MS = 500L

    /**
     * The clip playback uses for [range] in a file of [durationMs], or null for the whole file. An unusable range
     * (start past the end, end before start) never breaks playback: its bad half is dropped, and null results when
     * nothing is left. [durationMs] <= 0 means unknown: the end cannot be compared with it.
     */
    fun clipOf(range: CueRange?, durationMs: Long): CueRange? {
        range ?: return null
        var start = range.startMs.coerceAtLeast(0L)
        if (durationMs > 0 && start > durationMs - MIN_CLIP_MS) start = 0L
        var end = range.endMs
        if (end != null) {
            if (end - start < MIN_CLIP_MS) end = null
            else if (durationMs > 0 && end >= durationMs - END_TOLERANCE_MS) end = null
        }
        return if (start == 0L && end == null) null else CueRange(start, end)
    }

    /** Length of the clip, i.e. the song length the player shows. Whole file when there is no clip. */
    fun lengthMs(durationMs: Long, clipStartMs: Long?, clipEndMs: Long?): Long {
        if (clipStartMs == null && clipEndMs == null) return durationMs
        val start = clipStartMs ?: 0L
        val end = clipEndMs ?: durationMs
        return (end - start).coerceAtLeast(0L)
    }

    /** A position inside the clip (what the player reports) as a position in the file. */
    fun fileMs(clipStartMs: Long, positionMs: Long): Long = clipStartMs.coerceAtLeast(0L) + positionMs.coerceAtLeast(0L)

    /**
     * [current] with its start moved to [fileMs]; rejected when that is too close to the end of the file or to the
     * current end. A start within [MIN_CLIP_MS] of zero removes the start; no cue left is `Changed(null)`.
     */
    fun withStart(current: CueRange?, fileMs: Long, durationMs: Long): Edit {
        val start = if (fileMs < MIN_CLIP_MS) 0L else fileMs
        if (durationMs > 0 && start > durationMs - MIN_CLIP_MS) return Edit.Rejected
        val end = current?.endMs
        if (end != null && end - start < MIN_CLIP_MS) return Edit.Rejected
        return Edit.Changed(normalise(CueRange(start, end)))
    }

    /** [current] with its end moved to [fileMs]; rejected when it is not at least [MIN_CLIP_MS] after the start. */
    fun withEnd(current: CueRange?, fileMs: Long, durationMs: Long): Edit {
        val start = current?.startMs ?: 0L
        if (fileMs - start < MIN_CLIP_MS) return Edit.Rejected
        val end = if (durationMs > 0 && fileMs >= durationMs - END_TOLERANCE_MS) null else fileMs
        return Edit.Changed(normalise(CueRange(start, end)))
    }

    /**
     * A start-only cue [startMs] moved by [deltaMs] and kept usable by [clipOf]'s rules: never under [MIN_CLIP_MS]
     * (that would be no start at all) and, with a known [durationMs], never past `durationMs - MIN_CLIP_MS`. A file too
     * short for any start returns [MIN_CLIP_MS] unchanged; the caller's Accept then stores a cue `clipOf` plays whole.
     */
    fun nudgedStart(startMs: Long, deltaMs: Long, durationMs: Long): Long {
        val target = startMs + deltaMs
        val max = if (durationMs > 0) durationMs - MIN_CLIP_MS else Long.MAX_VALUE
        if (max < MIN_CLIP_MS) return MIN_CLIP_MS
        return target.coerceIn(MIN_CLIP_MS, max)
    }

    fun clearStart(current: CueRange?): CueRange? = current?.let { normalise(CueRange(0L, it.endMs)) }

    fun clearEnd(current: CueRange?): CueRange? = current?.let { normalise(CueRange(it.startMs, null)) }

    /** Song ids whose cue differs between [before] and [after] (added, changed or removed). */
    fun changedIds(before: Map<Long, CueRange>, after: Map<Long, CueRange>): Set<Long> =
        (before.keys + after.keys).filterTo(HashSet()) { before[it] != after[it] }

    private fun normalise(r: CueRange): CueRange? = if (r.startMs <= 0L && r.endMs == null) null else r

    sealed interface Edit {
        /** [range] is the new stored cue; null = no cue left, delete the row. */
        data class Changed(val range: CueRange?) : Edit
        data object Rejected : Edit
    }
}

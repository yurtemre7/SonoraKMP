package de.yurtemre.sonora.shared.library.notes

import de.yurtemre.sonora.shared.library.cue.CuePoints
import kotlin.math.abs

/** A private note anchored to [positionMs] (file time) of a song (roadmap rank 43). Never leaves the device. */
data class LinerNote(
    val id: Long,
    val songId: Long,
    val positionMs: Long,
    val text: String,
    val createdAtMs: Long,
)

/** One tick on the seek bar: [fraction] 0..1 of the bar, [noteId] of the note it stands for. */
data class NoteTick(val noteId: Long, val fraction: Float)

/** Pure rules for liner notes: validation, typed times, seek-bar ticks and clip-relative positions. */
object LinerNotes {
    /** Longest note text (characters, after trimming). */
    const val MAX_TEXT = 500

    /** Most notes one song may hold; keeps the seek bar legible and the table bounded. */
    const val MAX_PER_SONG = 100

    sealed interface Check {
        /** [text] is trimmed; [positionMs] is clamped into the file. */
        data class Ok(val text: String, val positionMs: Long) : Check
        data object Empty : Check
        data object TooLong : Check
    }

    /** Validates a note; the position is clamped to `0..durationMs` (when the duration is known). */
    fun check(text: String, positionMs: Long, durationMs: Long): Check {
        val t = text.trim()
        if (t.isEmpty()) return Check.Empty
        if (t.length > MAX_TEXT) return Check.TooLong
        var p = positionMs.coerceAtLeast(0L)
        if (durationMs > 0) p = p.coerceAtMost(durationMs)
        return Check.Ok(t, p)
    }

    /**
     * Parses a typed time: `s`, `m:ss` or `h:mm:ss`, with an optional `.t` fraction (up to 3 digits) on the seconds.
     * Minutes and seconds past 59 are accepted only in the leading field (`90` and `90:00` are fine, `1:75` is not).
     * Returns null for anything else.
     */
    fun parseTime(input: String): Long? {
        val s = input.trim()
        if (s.isEmpty() || s.length > 12) return null
        val parts = s.split(':')
        if (parts.size > 3) return null
        val last = parts.last()
        val secWhole: String
        var millis = 0L
        val dot = last.indexOf('.')
        if (dot >= 0) {
            secWhole = last.substring(0, dot)
            val frac = last.substring(dot + 1)
            if (frac.isEmpty() || frac.length > 3 || !frac.all { it in '0'..'9' }) return null
            millis = frac.padEnd(3, '0').toLong()
        } else {
            secWhole = last
        }
        val fields = parts.dropLast(1) + secWhole
        if (fields.any { it.isEmpty() || it.length > 6 || !it.all { c -> c in '0'..'9' } }) return null
        val nums = fields.map { it.toLong() }
        if (nums.drop(1).any { it > 59 }) return null
        var total = 0L
        for (n in nums) total = total * 60 + n
        return total * 1000 + millis
    }

    /** A file position as a position the player reports (relative to the clip). */
    fun clipRelativeMs(fileMs: Long, clipStartMs: Long): Long = fileMs - clipStartMs.coerceAtLeast(0L)

    /** A player position as a file position (same as [CuePoints.fileMs]). */
    fun fileMs(clipStartMs: Long, positionMs: Long): Long = CuePoints.fileMs(clipStartMs, positionMs)

    /**
     * Seek-bar ticks for [notes]. The bar shows the clip `[clipStartMs, clipEndMs)` of a file of [durationMs]
     * (`clipEndMs` null = file end); notes outside the clip get no tick. Ticks are ordered by position.
     */
    fun ticks(notes: List<LinerNote>, durationMs: Long, clipStartMs: Long? = null, clipEndMs: Long? = null): List<NoteTick> {
        val length = CuePoints.lengthMs(durationMs, clipStartMs, clipEndMs)
        if (length <= 0) return emptyList()
        val start = clipStartMs?.coerceAtLeast(0L) ?: 0L
        return notes.mapNotNull { n ->
            val rel = n.positionMs - start
            if (rel < 0 || rel > length) null else NoteTick(n.id, (rel.toFloat() / length).coerceIn(0f, 1f))
        }.sortedBy { it.fraction }
    }

    /**
     * The tick nearest to [fraction] on a bar [widthPx] wide, within [slopPx]; null when none is that close. Used to
     * resolve a tap on the tick strip.
     */
    fun nearestTick(ticks: List<NoteTick>, fraction: Float, widthPx: Float, slopPx: Float): NoteTick? {
        if (widthPx <= 0f) return null
        val best = ticks.minByOrNull { abs(it.fraction - fraction) } ?: return null
        return if (abs(best.fraction - fraction) * widthPx <= slopPx) best else null
    }
}

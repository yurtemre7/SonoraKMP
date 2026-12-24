package de.yurtemre.sonora.shared.audio

import de.yurtemre.sonora.shared.model.Song
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Why a transition does not use the overlapping crossfade. */
enum class CrossfadeSkipReason { Disabled, SameAlbum, RepeatOne, InJam, ManualSkip, TrackTooShort, SleepTimerInFade, SectionRepeats }

/** Outcome of [CrossfadePolicy.decide]. [fadeInOnly] is set for a manual skip: no overlap, the incoming track just fades in. */
data class CrossfadeDecision(val overlap: Boolean, val skipReason: CrossfadeSkipReason? = null, val fadeInOnly: Boolean = false)

/** When to build the tail player and when to start the fade, in positions of the outgoing track. */
data class CrossfadeSchedule(val buildTailAtMs: Long, val startFadeAtMs: Long)

/**
 * Pure rules for the overlapping crossfade (docs/AUDIO_DESIGN.md section 2, D-83). No playback wiring: the controller
 * feeds in the facts and gets a decision, a schedule and the equal-power gains.
 */
object CrossfadePolicy {
    /** The tail player is built this long before the fade starts. */
    const val TAIL_LEAD_MS = 5_000L

    /** A track must be at least this many times the fade long to take part in a crossfade. */
    const val MIN_TRACK_FADE_FACTOR = 3

    fun decide(
        fadeMs: Long,
        outgoing: Song,
        incoming: Song?,
        repeatOne: Boolean = false,
        inJam: Boolean = false,
        manualSkip: Boolean = false,
        sleepTimerRemainingMs: Long? = null,
        sectionRepeats: Boolean = false,
    ): CrossfadeDecision {
        fun skip(r: CrossfadeSkipReason, fadeIn: Boolean = false) = CrossfadeDecision(false, r, fadeIn)
        if (fadeMs <= 0L || incoming == null) return skip(CrossfadeSkipReason.Disabled)
        if (inJam) return skip(CrossfadeSkipReason.InJam)
        if (manualSkip) return skip(CrossfadeSkipReason.ManualSkip, fadeIn = true)
        if (repeatOne) return skip(CrossfadeSkipReason.RepeatOne)
        if (sectionRepeats) return skip(CrossfadeSkipReason.SectionRepeats) // the song goes back before it ends
        if (sameAlbum(outgoing, incoming)) return skip(CrossfadeSkipReason.SameAlbum)
        val min = fadeMs * MIN_TRACK_FADE_FACTOR
        if (outgoing.durationMs < min || incoming.durationMs < min) return skip(CrossfadeSkipReason.TrackTooShort)
        // The timer fires while the fade is still running: the fade would be cut off.
        if (sleepTimerRemainingMs != null && sleepTimerRemainingMs < fadeMs) return skip(CrossfadeSkipReason.SleepTimerInFade)
        return CrossfadeDecision(true)
    }

    /** True when both songs belong to one album (same rule as [SleepAlbumRun]); songs without an album never match. */
    fun sameAlbum(a: Song, b: Song): Boolean {
        val ka = SleepAlbumRun.albumKey(a) ?: return false
        return ka == SleepAlbumRun.albumKey(b)
    }

    /** Positions in the outgoing track of length [durationMs]: tail player at T-(fade+5 s), fade at T-fade (never below 0). */
    fun schedule(durationMs: Long, fadeMs: Long): CrossfadeSchedule {
        val start = (durationMs - fadeMs).coerceAtLeast(0L)
        val build = (durationMs - fadeMs - TAIL_LEAD_MS).coerceAtLeast(0L)
        return CrossfadeSchedule(build, start)
    }

    /** Equal-power gain of the outgoing track at [progress] (0..1, clamped): cos(p*pi/2). */
    fun outGain(progress: Float): Float = cos(clamp(progress) * (PI.toFloat() / 2f))

    /** Equal-power gain of the incoming track at [progress] (0..1, clamped): sin(p*pi/2). */
    fun inGain(progress: Float): Float = sin(clamp(progress) * (PI.toFloat() / 2f))

    private fun clamp(p: Float) = if (p.isNaN()) 0f else p.coerceIn(0f, 1f)
}

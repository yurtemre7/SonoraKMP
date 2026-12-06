package de.yurtemre.sonora.shared.audio

/** Where one overlapping crossfade is. [Idle] = nothing planned for the current track. */
enum class CrossfadePhase { Idle, TailPending, TailReady, Fading }

/**
 * Pure phase tracking of one overlapping crossfade (docs/AUDIO_DESIGN.md section 2): Idle, tail player being prepared
 * (TailPending), tail ready, fading. Every transition method returns whether it was legal, so the playback wiring
 * can ignore stale messages (a build or fade message that fires after a seek aborted the plan).
 * Not thread-safe: used on the player's application thread.
 */
class CrossfadeStateMachine {
    var phase: CrossfadePhase = CrossfadePhase.Idle
        private set

    /** The tail player was built and is preparing. Only from Idle. */
    fun tailBuilt(): Boolean = move(CrossfadePhase.Idle, CrossfadePhase.TailPending)

    /** The tail player finished preparing. Only from TailPending. */
    fun tailReady(): Boolean = move(CrossfadePhase.TailPending, CrossfadePhase.TailReady)

    /** The fade starts. Only when the tail is ready: an unready tail means no overlap for this transition. */
    fun startFade(): Boolean = move(CrossfadePhase.TailReady, CrossfadePhase.Fading)

    /** The fade ran out (or the tail ended). Only from Fading. */
    fun finish(): Boolean = move(CrossfadePhase.Fading, CrossfadePhase.Idle)

    /** Seek, skip, error, setting off: back to Idle from anywhere. True when something was running that needs cleaning up. */
    fun abort(): Boolean {
        val wasRunning = phase != CrossfadePhase.Idle
        phase = CrossfadePhase.Idle
        return wasRunning
    }

    val isFading: Boolean get() = phase == CrossfadePhase.Fading

    private fun move(from: CrossfadePhase, to: CrossfadePhase): Boolean {
        if (phase != from) return false
        phase = to
        return true
    }

    companion object {
        /** Fade progress 0..1 after [elapsedMs] of a [fadeMs] fade; 1 for a non-positive fade. */
        fun progress(elapsedMs: Long, fadeMs: Long): Float =
            if (fadeMs <= 0L) 1f else (elapsedMs.toFloat() / fadeMs.toFloat()).coerceIn(0f, 1f)

        /** Position in the (clipped) tail item that matches [outgoingPositionMs] of the outgoing track; never negative. */
        fun tailPosition(outgoingPositionMs: Long, tailStartMs: Long): Long = (outgoingPositionMs - tailStartMs).coerceAtLeast(0L)
    }
}

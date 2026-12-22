package de.yurtemre.sonora.shared.library.cue

/** The two previews of a suggestion: the song from 0:00, or from the (possibly nudged) suggested start. */
enum class CuePreviewKind { Original, WithCue }

/** What one preview plays: [songId] from [fromMs] (file ms). */
data class CuePreviewTarget(val songId: Long, val kind: CuePreviewKind, val fromMs: Long)

/**
 * Pure state of the suggested cue points preview (D-122): which preview plays and whether main playback gets resumed
 * when the last preview ends. The screen owns the player and asks this holder what to do; nothing here touches audio.
 *
 * Rules: main playback is paused before a preview when it is active (playing, buffering or about to play) and resumed
 * after the last preview only if it was active before the first one. When something else takes the audio (focus
 * loss, an external pause, a playback error) or the user starts main playback during the session, the preview stops
 * and main playback is left alone: no later pause, no resume.
 *
 * Play and pause commands reach the main player with a delay. A preview started right after a resume is therefore
 * treated as if main were already active again. After every pause this session asks for, main's reports may flip for
 * [SETTLE_MS] (a late resume, the fade-out still running) and are not taken for a start by the user; if main is still
 * active after that, it is one ([mainTookOver]). Times are any monotonic clock in ms.
 */
class CuePreviewSession(private val previewMs: Long = PREVIEW_MS) {
    var active: CuePreviewTarget? = null
        private set

    /** Main playback was active when the first preview of this session started. */
    var resumeMain: Boolean = false
        private set

    private var mainActive = false

    /** [stop] asked for a resume that main playback has not reported yet. */
    private var resumePending = false

    /** Until this time main may still report the state from before our pause. */
    private var settlesAtMs = Long.MIN_VALUE

    /** Whether tapping [kind] of [songId] stops the preview (it is the one playing) instead of starting one. */
    fun isPlaying(songId: Long, kind: CuePreviewKind): Boolean = active?.let { it.songId == songId && it.kind == kind } == true

    /**
     * Starts (or switches to) [target]; [mainActiveNow] is whether main playback plays or is about to. Returns true
     * when the caller must pause main playback first.
     */
    fun start(target: CuePreviewTarget, mainActiveNow: Boolean, nowMs: Long): Boolean {
        val mainActiveOrResuming = mainActiveNow || resumePending
        if (mainActiveOrResuming && active == null) resumeMain = true
        if (mainActiveOrResuming) settlesAtMs = nowMs + SETTLE_MS
        resumePending = false
        active = target
        return mainActiveOrResuming
    }

    /** The preview ends normally (tapped again, time up, end of file, screen closed). Returns true: resume main. */
    fun stop(): Boolean {
        active = null
        val resume = resumeMain
        resumeMain = false
        // Still active means the pause was never reported, so no resume report will follow either.
        resumePending = resume && !mainActive
        return resume
    }

    /** Something else owns the audio now (focus loss, external pause, error): stop, and never resume main. */
    fun interrupt() {
        active = null
        resumeMain = false
        resumePending = false
    }

    /**
     * Main playback's state changed to [nowActive] (feed every change, also while no preview plays, so a pause this
     * screen asked for is never mistaken for a start). Returns true when the user started main playback during a
     * preview: the caller stops the preview player, and main playback is left alone (the session is interrupted).
     */
    fun onMainActiveChanged(nowActive: Boolean, nowMs: Long): Boolean {
        val started = nowActive && !mainActive
        mainActive = nowActive
        if (started) resumePending = false
        return started && mainTookOver(nowMs)
    }

    /**
     * Whether main playback is active during a preview although our pause has settled: the user started it. Interrupts
     * the session then. Ask regularly while a preview plays, so a start within the settling time is still noticed.
     */
    fun mainTookOver(nowMs: Long): Boolean {
        if (active == null || !mainActive || nowMs < settlesAtMs) return false
        interrupt()
        return true
    }

    /** Share of the preview played at [positionMs] of the file, 0..1. */
    fun progress(positionMs: Long): Float {
        val t = active ?: return 0f
        return ((positionMs - t.fromMs).coerceAtLeast(0L).toFloat() / previewMs).coerceIn(0f, 1f)
    }

    /**
     * One look at the preview player. [playWhenReady] false means something paused it (we never do while a preview
     * is active); [ended] is the end of the file; time up is [previewMs] after the start point, so buffering never
     * shortens it.
     */
    fun tick(positionMs: Long, playWhenReady: Boolean, ended: Boolean): Tick {
        val t = active ?: return Tick.Idle
        return when {
            !playWhenReady -> Tick.Interrupted
            ended || positionMs - t.fromMs >= previewMs -> Tick.Finished
            else -> Tick.Playing
        }
    }

    enum class Tick { Idle, Playing, Finished, Interrupted }

    companion object {
        /** How long a preview plays before it stops by itself. */
        const val PREVIEW_MS = 12_000L

        /** Time for a pause to show up in main playback's state: its 400 ms fade-out plus the session round trips. */
        const val SETTLE_MS = 1_000L
    }
}

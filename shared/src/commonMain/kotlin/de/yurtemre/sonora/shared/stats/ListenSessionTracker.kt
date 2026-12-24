package de.yurtemre.sonora.shared.stats

import de.yurtemre.sonora.shared.repo.api.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToLong
import kotlin.time.Instant

/** Stats events emitted by [ListenSessionTracker] (STAT-01, STAT-02). */
sealed interface StatsEvent {
    data class RecordRecent(val songId: Long, val atMs: Long) : StatsEvent
    /** Weekday / local date are derived from [atMs] by the recorder. */
    data class RecordComplete(val songId: Long, val atMs: Long, val playlistId: String?) : StatsEvent
    /** [positionMs] is where the track was left. */
    data class RecordSkip(val songId: Long, val positionMs: Long = 0) : StatsEvent
    /** One per track end (play_events row). [playedMs] = listened media time, [endPositionMs] = where it ended. */
    data class RecordPlayEnd(
        val songId: Long, val startedAtMs: Long, val endedAtMs: Long,
        val playedMs: Long, val endPositionMs: Long, val reason: PlayEndReason,
    ) : StatsEvent
    data class RecordRestart(val songId: Long) : StatsEvent
    data object RecordShuffleSession : StatsEvent
}

/**
 * Why a track ended. [code] is the stable value stored in `play_events.reason`; never renumber.
 * [Completed]: played to its end (auto-advance, repeat loop, end of queue). [Skipped]: left through "next".
 * [Seeked]: left early any other way (previous, jump in the queue, a new song picked).
 */
enum class PlayEndReason(val code: Int) {
    Completed(0), Skipped(1), Seeked(2);

    companion object { fun fromCode(code: Int): PlayEndReason? = entries.firstOrNull { it.code == code } }
}

/**
 * Event-driven listen-session tracker (STAT-01/02, audit/data §11.1, audit/playback §7.2).
 * The host feeds player events with current positions, owns the one-shot timer via [schedule]
 * (delay ms, or null = cancel) and calls [onTimerFired] with the then-current position.
 *
 * Departs from Flutter: milestones count accumulated *listened* media time (forward progress while
 * playing), so seeking forward never adds time; a backward seek below 3 s starts a new session.
 */
class ListenSessionTracker(
    private val clock: Clock,
    private val schedule: (Long?) -> Unit,
    private val emit: (StatsEvent) -> Unit,
) {
    private var songId: Long? = null
    private var durationMs = 0L
    private var playlistId: String? = null
    private var playing = false
    private var speed = 1f
    private var positionMs = 0L
    private var listened = 0L
    private var recentDone = false
    private var completeDone = false
    private var pauseDepth = 0
    private var startedAtMs = 0L
    private var skipPending = false
    /** True from [onItemStarted] until the track's end event was emitted. */
    private var open = false

    /** Nesting counter: while > 0 nothing is emitted (restore). */
    fun pauseRecording() { pauseDepth++ }
    fun resumeRecording() { if (pauseDepth > 0) pauseDepth-- }
    val isRecordingPaused: Boolean get() = pauseDepth > 0

    /** New item, auto-advance or repeat-one loop: fresh playthrough. */
    fun onItemStarted(
        songId: Long?, durationMs: Long, playlistId: String?, positionMs: Long = 0, previousEndedNaturally: Boolean = false,
    ) {
        endTrack(if (previousEndedNaturally) PlayEndReason.Completed else null)
        this.songId = songId; open = songId != null; startedAtMs = clock.nowMs(); this.durationMs = durationMs; this.playlistId = playlistId
        this.positionMs = positionMs; resetSession(); rearm()
    }

    /** The library gave songs other ids: the track in progress is counted for the same song as before. */
    fun onSongIdsChanged(changes: Map<Long, Long>) { songId = songId?.let { changes[it] ?: it } }

    fun onPlayingChanged(playing: Boolean, positionMs: Long) { advance(positionMs); this.playing = playing; check() }

    fun onSpeedChanged(speed: Float, positionMs: Long) { advance(positionMs); this.speed = speed; check() }

    /** Seek: < 3 s from > 3 s counts a restart; any landing < 3 s resets the session. */
    fun onSeek(fromMs: Long, toMs: Long) {
        if (toMs < RESTART_MS && fromMs > RESTART_MS) record { StatsEvent.RecordRestart(it) }
        advance(fromMs)
        positionMs = toMs // the jump itself is not listened time
        if (toMs < RESTART_MS) resetSession()
        check()
    }

    /** The player moved on from the current item at [positionMs] (call before [onItemStarted] for the next one). */
    fun onLeaving(positionMs: Long) = advance(positionMs)

    /** The queue ran out: the current track completed and nothing follows. */
    fun onPlaybackEnded() = endTrack(PlayEndReason.Completed)

    /** UI "next": skip unless on the last queue item. [positionMs] is where the track is left. */
    fun onSkipNext(isLastItem: Boolean, positionMs: Long = this.positionMs) {
        if (isLastItem) return
        advance(positionMs)
        skipPending = true
        record { StatsEvent.RecordSkip(it, positionMs) }
    }

    /** UI "previous" with position > 3 s → restart. */
    fun onPrevious(positionMs: Long) { if (positionMs > RESTART_MS) record { StatsEvent.RecordRestart(it) } }

    fun onShuffleSessionStarted() { if (pauseDepth == 0) emit(StatsEvent.RecordShuffleSession) }

    fun onTimerFired(positionMs: Long) { advance(positionMs); check() }

    /** Media time listened in the current session. */
    val listenedMs: Long get() = listened

    private fun advance(toMs: Long) {
        if (playing && toMs > positionMs) listened += toMs - positionMs
        positionMs = toMs
    }

    /** Emits the play_events row for the open track. [forced] null = the skip flag decides, else seeked. */
    private fun endTrack(forced: PlayEndReason?) {
        val id = songId
        if (open && id != null) {
            val reason = forced ?: if (skipPending) PlayEndReason.Skipped else PlayEndReason.Seeked
            val end = if (reason == PlayEndReason.Completed && durationMs > 0) durationMs else positionMs
            if (pauseDepth == 0) {
                emit(StatsEvent.RecordPlayEnd(id, startedAtMs, clock.nowMs(), listened, end, reason))
            }
        }
        open = false; skipPending = false
    }

    private fun resetSession() { recentDone = false; completeDone = false; listened = 0 }

    private inline fun record(make: (Long) -> StatsEvent) {
        val id = songId ?: return
        if (pauseDepth == 0) emit(make(id))
    }

    private fun check() {
        val id = songId
        if (playing && id != null && durationMs > 0) {
            val reached = listened + TOLERANCE_MS
            val now = clock.nowMs()
            if (!recentDone && reached >= recentMilestone(durationMs)) {
                recentDone = true; record { StatsEvent.RecordRecent(it, now) }
            }
            if (!completeDone && reached >= completeMilestone(durationMs)) {
                completeDone = true; record { StatsEvent.RecordComplete(it, now, playlistId) }
            }
        }
        rearm()
    }

    private fun rearm() {
        if (!playing || songId == null || durationMs <= 0) return schedule(null)
        val rate = if (speed > 0f) speed else 1f // Flutter treats speed <= 0 as 1.0
        val next = listOfNotNull(
            recentMilestone(durationMs).takeIf { !recentDone },
            completeMilestone(durationMs).takeIf { !completeDone },
        ).minOrNull() ?: return schedule(null)
        schedule(((next - listened).coerceAtLeast(0) / rate).roundToLong())
    }

    companion object {
        const val RESTART_MS = 3_000L
        const val TOLERANCE_MS = 500L
        fun recentMilestone(durationMs: Long): Long =
            (durationMs * 0.25).roundToLong().coerceIn(10_000L, 30_000L).coerceAtMost(durationMs)
        fun completeMilestone(durationMs: Long): Long = (durationMs * 0.8).roundToLong()
    }
}

/** Retention window for `play_events` (see AppSettings.playEventRetentionMonths). */
object PlayEventRetention {
    private const val MONTH_MS = 2_629_800_000L // 30.4375 days

    /**
     * Events that started before the returned instant may be pruned; null = keep forever. From one year on, all of last
     * calendar year in [zone] is kept, so its Year in review stays complete until the next New Year.
     */
    fun cutoffMs(nowMs: Long, months: Int, zone: TimeZone): Long? {
        if (months <= 0) return null
        val rolling = nowMs - months * MONTH_MS
        if (months < 12) return rolling
        val lastYear = Instant.fromEpochMilliseconds(nowMs).toLocalDateTime(zone).year - 1
        return minOf(rolling, YearInReview.yearBoundsMs(lastYear, zone).first)
    }
}

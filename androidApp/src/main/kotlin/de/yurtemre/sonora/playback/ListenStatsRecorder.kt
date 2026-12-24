package de.yurtemre.sonora.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.stats.ListenSessionTracker
import de.yurtemre.sonora.shared.stats.PlayEndReason
import de.yurtemre.sonora.shared.stats.StatsEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Bridges Media3 player events to [ListenSessionTracker] (STAT-01) and forwards emitted
 * [StatsEvent]s to [StatsRepository]. Weekday (Sun=0) and local yyyy-MM-dd use the device zone.
 * Call [pauseRecording]/[resumeRecording] around state restore. Writes run in [writeScope], one after another in the
 * order they happened: it outlives the player, or the last song of a session would be lost.
 */
class ListenStatsRecorder(
    private val player: Player,
    private val repo: StatsRepository,
    private val scope: CoroutineScope,
    private val writeScope: CoroutineScope,
    clock: Clock = Clock { System.currentTimeMillis() },
    private val songIdOf: (MediaItem) -> Long? = { it.mediaId.toLongOrNull() },
    private val playlistIdOf: (MediaItem) -> String? = { it.mediaMetadata.extras?.getString(EXTRA_PLAYLIST_ID) },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) : Player.Listener {

    private var timerJob: Job? = null
    private val writes = Mutex()
    private var lastPosition = 0L
    private var earlyCompletion = false

    private val tracker = ListenSessionTracker(clock, ::schedule, ::forward)

    fun start() {
        player.addListener(this)
        itemStarted(player.currentMediaItem, player.currentPosition)
        tracker.onSpeedChanged(player.playbackParameters.speed, player.currentPosition)
        tracker.onPlayingChanged(player.isPlaying, player.currentPosition)
    }

    fun onSongIdsChanged(changes: Map<Long, Long>) = tracker.onSongIdsChanged(changes)

    /** Before the player itself is released: the song in progress ends here. */
    fun release() {
        player.removeListener(this)
        tracker.onReleased(player.currentPosition)
        timerJob?.cancel()
    }

    fun pauseRecording() { tracker.pauseRecording(); repo.pauseRecording() }
    fun resumeRecording() { tracker.resumeRecording(); repo.resumeRecording() }

    /** Explicit user actions the player cannot distinguish (P4-11 calls these). */
    /** [isLastItem]: the logical queue's last entry (the player's window can end before the queue does). */
    fun onSkipNext(isLastItem: Boolean) = tracker.onSkipNext(isLastItem, player.currentPosition)
    fun onPrevious() = tracker.onPrevious(player.currentPosition)
    fun onShuffleSessionStarted() = tracker.onShuffleSessionStarted()

    /**
     * The overlapping crossfade is about to move the player on to the next item early (a seek in Media3's eyes). Set
     * before that transition so the track left counts as completed; [expect] false withdraws it (the crossfade was
     * aborted before the transition came).
     */
    fun expectEarlyCompletion(expect: Boolean = true) { earlyCompletion = expect }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        tracker.onPlayingChanged(isPlaying, player.currentPosition)
    }

    override fun onPlaybackParametersChanged(params: PlaybackParameters) =
        tracker.onSpeedChanged(params.speed, player.currentPosition)

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val early = earlyCompletion && reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
        if (early) earlyCompletion = false
        val natural = early || reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
        itemStarted(mediaItem, player.currentPosition, natural)
        tracker.onPlayingChanged(player.isPlaying, player.currentPosition)
    }

    override fun onPlaybackStateChanged(state: Int) {
        if (state == Player.STATE_READY) {
            // Duration becomes known once ready.
            tracker.onTimerFired(player.currentPosition)
        }
        if (state == Player.STATE_ENDED) {
            tracker.onTimerFired(player.duration.coerceAtLeast(player.currentPosition))
            tracker.onPlaybackEnded()
        }
    }

    override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK && old.mediaItemIndex == new.mediaItemIndex) {
            tracker.onSeek(old.positionMs, new.positionMs)
        } else {
            // Exact end position for the play_events row of the track being left. The next one can sit at the same
            // index: a new queue, or repeat one.
            tracker.onLeaving(old.positionMs)
        }
        lastPosition = new.positionMs
    }

    private fun itemStarted(item: MediaItem?, positionMs: Long, previousEndedNaturally: Boolean = false) {
        val dur = player.duration.takeIf { it > 0 } ?: (item?.mediaMetadata?.durationMs ?: 0L)
        val songId = item?.let(songIdOf)
        tracker.onItemStarted(songId, dur, item?.let(playlistIdOf), positionMs, previousEndedNaturally)
    }

    private fun schedule(delayMs: Long?) {
        timerJob?.cancel()
        timerJob = delayMs?.let { d ->
            scope.launch { delay(d); tracker.onTimerFired(player.currentPosition) }
        }
    }

    private fun forward(event: StatsEvent) {
        writeScope.launch(start = CoroutineStart.UNDISPATCHED) {
            writes.withLock { write(event) }
        }
    }

    private suspend fun write(event: StatsEvent) {
        when (event) {
            is StatsEvent.RecordRecent -> repo.recordRecent(event.songId, event.atMs)
            is StatsEvent.RecordComplete -> {
                val local = Instant.ofEpochMilli(event.atMs).atZone(zone())
                val date = local.toLocalDate()
                repo.recordCompleteListen(
                    event.songId, event.atMs,
                    weekday = date.dayOfWeek.value % 7, // Sun=0
                    localDate = date.format(DateTimeFormatter.ISO_LOCAL_DATE),
                    playlistId = event.playlistId,
                    hour = local.hour,
                )
            }
            is StatsEvent.RecordSkip -> repo.recordSkip(event.songId)
            is StatsEvent.RecordPlayEnd -> repo.recordPlayEvent(
                event.songId, event.startedAtMs, event.endedAtMs, event.playedMs, event.endPositionMs, event.reason,
            )
            // Left here if the app never comes back to it; the end of the track replaces it.
            is StatsEvent.RecordPlaySoFar -> repo.recordPlayEvent(
                event.songId, event.startedAtMs, event.endedAtMs, event.playedMs, event.endPositionMs, PlayEndReason.Seeked,
            )
            is StatsEvent.RecordRestart -> repo.recordRestart(event.songId)
            StatsEvent.RecordShuffleSession -> repo.recordShuffleSession()
        }
    }

    companion object {
        const val EXTRA_PLAYLIST_ID = "sonora.playlistId"
    }
}

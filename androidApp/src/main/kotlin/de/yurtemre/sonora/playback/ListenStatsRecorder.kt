package de.yurtemre.sonora.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.scrobble.ListenBrainzScrobbler
import de.yurtemre.sonora.shared.scrobble.ScrobbleTrack
import de.yurtemre.sonora.shared.stats.ListenSessionTracker
import de.yurtemre.sonora.shared.stats.StatsEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Bridges Media3 player events to [ListenSessionTracker] (STAT-01) and forwards emitted
 * [StatsEvent]s to [StatsRepository]. Weekday (Sun=0) and local yyyy-MM-dd use the device zone.
 * Call [pauseRecording]/[resumeRecording] around state restore.
 */
class ListenStatsRecorder(
    private val player: Player,
    private val repo: StatsRepository,
    private val scope: CoroutineScope,
    clock: Clock = Clock { System.currentTimeMillis() },
    private val songIdOf: (MediaItem) -> Long? = { it.mediaId.toLongOrNull() },
    private val playlistIdOf: (MediaItem) -> String? = { it.mediaMetadata.extras?.getString(EXTRA_PLAYLIST_ID) },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    /** ListenBrainz (opt-in, the scrobbler checks its own gate). [trackOf] maps a song id to its raw tags. */
    private val scrobbler: ListenBrainzScrobbler? = null,
    private val trackOf: (Long) -> ScrobbleTrack? = { null },
    private val onListenQueued: () -> Unit = {},
) : Player.Listener {

    private var timerJob: Job? = null
    private var lastPosition = 0L
    private var current: Pair<Long, ScrobbleTrack>? = null
    private var nowPlayingSent = false
    private var nowPlayingJob: Job? = null
    private var earlyCompletion = false

    private val tracker = ListenSessionTracker(clock, ::schedule, ::forward)

    fun start() {
        player.addListener(this)
        itemStarted(player.currentMediaItem, player.currentPosition)
        tracker.onSpeedChanged(player.playbackParameters.speed, player.currentPosition)
        tracker.onPlayingChanged(player.isPlaying, player.currentPosition)
    }

    fun release() { player.removeListener(this); timerJob?.cancel(); nowPlayingJob?.cancel() }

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
        announceNowPlaying(isPlaying)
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
        } else if (old.mediaItemIndex != new.mediaItemIndex) {
            tracker.onLeaving(old.positionMs) // exact end position for the play_events row of the track being left
        }
        lastPosition = new.positionMs
    }

    private fun itemStarted(item: MediaItem?, positionMs: Long, previousEndedNaturally: Boolean = false) {
        val dur = player.duration.takeIf { it > 0 } ?: (item?.mediaMetadata?.durationMs ?: 0L)
        val songId = item?.let(songIdOf)
        // The tracker emits the end of the previous track synchronously here, so `current` still is that track.
        tracker.onItemStarted(songId, dur, item?.let(playlistIdOf), positionMs, previousEndedNaturally)
        current = songId?.let { id -> trackOf(id)?.let { id to it } }
        nowPlayingSent = false
        nowPlayingJob?.cancel()
    }

    private fun schedule(delayMs: Long?) {
        timerJob?.cancel()
        timerJob = delayMs?.let { d ->
            scope.launch { delay(d); tracker.onTimerFired(player.currentPosition) }
        }
    }

    /** `playing_now` once a song has been playing for 3 s, so skipping through a queue sends nothing. */
    private fun announceNowPlaying(isPlaying: Boolean) {
        val sc = scrobbler ?: return
        nowPlayingJob?.cancel()
        val track = current?.second
        if (!isPlaying || nowPlayingSent || track == null) return
        nowPlayingJob = scope.launch {
            delay(NOW_PLAYING_DELAY_MS)
            if (tracker.isRecordingPaused) return@launch
            nowPlayingSent = true
            sc.nowPlaying(track)
        }
    }

    private fun forward(event: StatsEvent) {
        val ended = (event as? StatsEvent.RecordPlayEnd)
            ?.let { e -> current?.takeIf { it.first == e.songId }?.second?.let { track -> e to track } }
        scope.launch {
            if (ended != null && scrobbler != null) {
                val (e, track) = ended
                if (scrobbler.onTrackEnded(track, e.startedAtMs, e.playedMs)) onListenQueued()
            }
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
                is StatsEvent.RecordRestart -> repo.recordRestart(event.songId)
                StatsEvent.RecordShuffleSession -> repo.recordShuffleSession()
            }
        }
    }

    companion object {
        const val EXTRA_PLAYLIST_ID = "sonora.playlistId"
        private const val NOW_PLAYING_DELAY_MS = 3_000L
    }
}

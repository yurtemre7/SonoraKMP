package de.yurtemre.sonora.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import de.yurtemre.sonora.shared.audio.AbLoopState

/**
 * Service-side A–B section repeat driver.
 *
 * Schedules a repeating ExoPlayer [PlayerMessage] at [AbLoopState.endMs] so looping happens on the player's
 * own clock (zero polling, works with the screen off) and clears automatically on track change or mirror mode.
 */
@OptIn(UnstableApi::class)
internal class AbLoopController(
    private val exo: ExoPlayer,
    private val currentSongId: () -> Long?,
    private val onChanged: () -> Unit,
) {
    var state: AbLoopState? = null
        private set

    private var message: PlayerMessage? = null

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val active = state ?: return
            if (currentSongId() != active.songId) clear()
            else reschedule()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (state?.isActive == true) reschedule()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val active = state ?: return
            if (!active.isActive) return
            if (playbackState == Player.STATE_ENDED && currentSongId() == active.songId) {
                exo.seekTo(active.startMs)
                exo.playWhenReady = true
            }
        }
    }

    init {
        exo.addListener(listener)
    }

    fun setPointA(positionMs: Long? = null) {
        val songId = currentSongId() ?: return
        val duration = durationOrZero()
        val pos = positionMs ?: exo.currentPosition.coerceAtLeast(0L)
        state = AbLoopState.setPointA(songId, pos, duration)
        reschedule()
        onChanged()
    }

    fun setPointB(positionMs: Long? = null) {
        val songId = currentSongId() ?: return
        val duration = durationOrZero()
        val pos = positionMs ?: exo.currentPosition.coerceAtLeast(0L)
        val cur = state?.takeIf { it.songId == songId } ?: AbLoopState.setPointA(songId, 0L, duration)
        val next = AbLoopState.setPointB(cur, pos, duration) ?: return
        state = next
        reschedule()
        if (next.shouldLoopBack(exo.currentPosition)) {
            exo.seekTo(next.startMs)
        }
        onChanged()
    }

    fun setRange(startMs: Long, endMs: Long) {
        val songId = currentSongId() ?: return
        val duration = durationOrZero()
        val next = AbLoopState.fromRange(songId, startMs, endMs, duration) ?: return
        state = next
        reschedule()
        if (exo.currentPosition < next.startMs || next.shouldLoopBack(exo.currentPosition)) {
            exo.seekTo(next.startMs)
        }
        onChanged()
    }

    fun clear() {
        val had = state != null
        cancelMessage()
        state = null
        if (had) onChanged()
    }

    fun release() {
        cancelMessage()
        exo.removeListener(listener)
        state = null
    }

    private fun durationOrZero(): Long = exo.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L

    private fun cancelMessage() {
        runCatching { message?.cancel() }
        message = null
    }

    private fun reschedule() {
        cancelMessage()
        val active = state?.takeIf { it.isActive } ?: return
        val endMs = active.endMs ?: return
        val itemIndex = exo.currentMediaItemIndex
        if (itemIndex == C.INDEX_UNSET || itemIndex >= exo.mediaItemCount) return
        message = exo.createMessage { _, _ ->
            val latest = state
            if (latest != null && latest.isActive && currentSongId() == latest.songId) {
                exo.seekTo(latest.startMs)
            }
        }
            .setLooper(exo.applicationLooper)
            .setPosition(itemIndex, endMs)
            .setDeleteAfterDelivery(false)
            .send()
    }
}

package de.yurtemre.sonora.playback

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.queue.PositionDecision
import de.yurtemre.sonora.shared.queue.ResumeRule
import de.yurtemre.sonora.shared.settings.RememberedPositionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * "Remember position" for long tracks: keeps where a long song was left (pause, stop, skip away, app exit) and
 * resumes there when that song starts again. The rules live in [ResumeRule]; this only feeds them from the player.
 * Writes are in-memory and debounced by [RememberedPositionStore]. All calls on the player's application thread.
 */
@OptIn(UnstableApi::class)
class PositionMemory(
    private val player: Player,
    private val store: RememberedPositionStore,
    scope: CoroutineScope,
    /** The song behind a queue item, or null when unknown. */
    private val songOf: (MediaItem) -> Song?,
    /** The "remember position" setting in minutes (0 = never). */
    private val thresholdMinutes: () -> Int,
    /** False while a Jam guest mirrors the host: that playback is not the listener's own. */
    private val active: () -> Boolean,
) : Player.Listener {
    /** The songs of the last few items, so an item that has just been left can still be resolved. */
    private val known = LinkedHashMap<String, Song>()

    init {
        scope.launch { store.load() }
        player.addListener(this)
    }

    fun release() = player.removeListener(this)

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (mediaItem == null) return
        val song = songOf(mediaItem) ?: return
        known.remove(mediaItem.mediaId)
        known[mediaItem.mediaId] = song
        while (known.size > KNOWN_ITEMS) known.remove(known.keys.first())
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT || !active()) return
        // A start that already has a position (restored session, queue edit) is not a fresh start.
        if (player.currentPosition > FRESH_START_MS) return
        val resume = ResumeRule.resumeFrom(store.peek(song.filePath), song.playbackDurationMs, thresholdMinutes()) ?: return
        player.seekTo(resume)
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        val old = oldPosition.mediaItem ?: return
        if (old.mediaId == newPosition.mediaItem?.mediaId) return // a seek inside the same item
        leave(known[old.mediaId], oldPosition.positionMs)
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (!isPlaying) rememberCurrent()
    }

    /** Remembers the playing song's position now (periodic tick while playing, app exit). */
    fun rememberCurrent() {
        val item = player.currentMediaItem ?: return
        leave(known[item.mediaId], player.currentPosition)
    }

    /** App exit: remember, and write the file at once. */
    fun flush() {
        rememberCurrent()
        store.flush()
    }

    private fun leave(song: Song?, positionMs: Long) {
        song ?: return
        if (!active()) return
        when (val d = ResumeRule.onLeave(positionMs, song.playbackDurationMs, thresholdMinutes())) {
            is PositionDecision.Save -> store.remember(song.filePath, d.positionMs)
            PositionDecision.Clear -> store.forget(song.filePath)
            PositionDecision.Ignore -> Unit
        }
    }

    private companion object {
        const val KNOWN_ITEMS = 4
        const val FRESH_START_MS = 1_500L
    }
}

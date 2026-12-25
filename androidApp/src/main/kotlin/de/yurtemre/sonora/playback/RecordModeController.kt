package de.yurtemre.sonora.playback

import android.os.SystemClock
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.record.RecordModeTracker
import de.yurtemre.sonora.shared.record.RecordSides
import de.yurtemre.sonora.shared.record.RecordSide
import de.yurtemre.sonora.shared.record.RecordView
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * "Play as record": plays an album in order and tells the UI which side is playing. Nothing is stored: the sides
 * follow from the album order (see [RecordModeTracker]), and the session lasts while the queue stays that album.
 * Lives as long as the process; [start] is called once from the main activity.
 */
class RecordModeController(
    private val playback: PlaybackConnection,
    private val settings: SettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val tracker = RecordModeTracker()
    private val _view = MutableStateFlow<RecordView?>(null)
    private var started = false
    private var flipJob: Job? = null

    /** Side and track of the loaded record, or null when record mode is not active. */
    val view: StateFlow<RecordView?> = _view.asStateFlow()

    fun start() {
        if (started) return
        started = true
        scope.launch {
            playback.queue.collect { q ->
                val update = tracker.onQueue(q.items.map { it.song.id }, q.currentIndex, SystemClock.elapsedRealtime())
                _view.value = update.view
                if (update.view == null) flipJob?.cancel()
                if (update.flipStarted) onFlip(q.currentIndex)
            }
        }
    }

    /** Lays [tracks] (album order) out as a record and plays it from the first track of [side]. */
    fun playAsRecord(tracks: List<Song>, side: RecordSide = RecordSide.A) {
        if (tracks.isEmpty()) return
        val session = RecordSides.session(tracks)
        tracker.begin(session, SystemClock.elapsedRealtime())
        val first = if (side == RecordSide.B && session.hasTwoSides) session.sideACount else 0
        playback.playSong(tracks[first], tracks)
    }

    /** The Flip card was dismissed; a running flip pause still ends on its own. */
    fun dismissFlip() {
        tracker.dismissFlip()
        _view.value = _view.value?.copy(flipPending = false)
    }

    /** "Play Side B now": ends the flip pause early. */
    fun playSideB() {
        flipJob?.cancel()
        playback.play()
        dismissFlip()
    }

    private fun onFlip(flipIndex: Int) {
        flipJob?.cancel()
        flipJob = scope.launch {
            if (!settings.settings.first().recordFlipPause) return@launch
            playback.pause()
            delay(FLIP_PAUSE_MS)
            // Resume only if the user left things as they were: still on Side B's first track, still paused.
            val stillThere = playback.queue.value.currentIndex == flipIndex
            if (stillThere && !playback.player.value.isPlaying) playback.play()
        }
    }

    companion object {
        /** How long the record stays flipped over before Side B starts by itself. */
        const val FLIP_PAUSE_MS = 8_000L
    }
}

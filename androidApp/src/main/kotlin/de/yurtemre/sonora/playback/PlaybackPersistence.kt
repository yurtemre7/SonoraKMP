package de.yurtemre.sonora.playback

import de.yurtemre.sonora.shared.settings.PlaybackStateStore
import de.yurtemre.sonora.shared.settings.SavedPlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Last-session persistence (PLAY-24, audit/playback §11). The service calls the `on*` hooks; [snapshot] and
 * [positionMs] are read on [scope]'s thread (main). Restore is paused at the saved position.
 */
class PlaybackPersistence(
    private val store: PlaybackStateStore,
    private val scope: CoroutineScope,
    /** Current queue/song/shuffle snapshot, or null when nothing is loaded. */
    private val snapshot: () -> SavedPlaybackState?,
    private val positionMs: () -> Long,
    /** "Restore last played song" setting. */
    private val restoreEnabled: suspend () -> Boolean,
    /** Called with every periodic position save while playing (cheap, in-memory consumers only). */
    private val onPeriodic: () -> Unit = {},
    /** Scope for one-shot writes ([saveNow], [clear]); pass a process-lifetime I/O scope so writes outlive teardown. */
    private val writeScope: CoroutineScope = scope,
) {
    private var periodic: Job? = null

    /** A Jam guest's mirrored queue is loaded: nothing is saved, so the store keeps the guest's own queue. */
    private var mirroring = false

    /** Saves the current (own) queue one last time, then stops saving until [endMirror]. */
    fun beginMirror() {
        if (mirroring) return
        saveNow()
        periodic?.cancel(); periodic = null
        mirroring = true
    }

    /** Saving resumes; the next save stores whatever is loaded then (the restored own queue). */
    fun endMirror() {
        mirroring = false
    }

    private var pendingSave: Job? = null

    /** Also called after every queue edit (see `QueueController.onCurrentChanged`); bursts of edits save once. */
    fun onTrackChanged() {
        if (mirroring) return
        pendingSave?.cancel()
        pendingSave = scope.launch {
            delay(SAVE_DEBOUNCE_MS)
            saveNow()
        }
    }

    fun onIsPlayingChanged(playing: Boolean) {
        if (mirroring) return
        if (playing) {
            if (periodic?.isActive == true) return
            periodic = scope.launch {
                while (isActive) {
                    delay(PERIODIC_MS)
                    val pos = positionMs()
                    store.savePosition(pos)
                    onPeriodic()
                }
            }
        } else {
            periodic?.cancel(); periodic = null
            saveNow() // pause trigger
        }
    }

    fun saveNow() {
        if (mirroring) return
        pendingSave?.cancel(); pendingSave = null
        val s = snapshot() ?: return
        writeScope.launch { store.save(s) }
    }

    /** Saved state to load (paused, seek to [SavedPlaybackState.positionMs]); null if disabled or none saved. */
    suspend fun loadForRestore(): SavedPlaybackState? =
        if (restoreEnabled()) store.load()?.takeIf { it.queueIds.isNotEmpty() || it.songId > 0 } else null

    /** Close player / notification swipe-away / task removed. */
    fun clear() {
        if (mirroring) return // the saved session is a Jam guest's own queue: it must survive
        periodic?.cancel(); periodic = null
        pendingSave?.cancel(); pendingSave = null
        writeScope.launch { store.clear() }
    }

    companion object {
        const val PERIODIC_MS = 15_000L
        const val SAVE_DEBOUNCE_MS = 500L
    }
}

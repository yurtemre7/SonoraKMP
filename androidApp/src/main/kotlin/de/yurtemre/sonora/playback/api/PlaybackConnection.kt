package de.yurtemre.sonora.playback.api

import de.yurtemre.sonora.shared.model.EqPreset
import de.yurtemre.sonora.shared.model.MfxPreset
import de.yurtemre.sonora.shared.model.QueueState
import de.yurtemre.sonora.shared.model.RepeatMode
import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * UI-facing playback contract (P1-10). Implemented by a MediaController-backed
 * `PlaybackConnectionImpl` (P4-12). Every PLAY-* user action has a command here.
 */
interface PlaybackConnection {
    val player: StateFlow<PlayerUiState>
    val queue: StateFlow<QueueUiState>
    val sleepTimer: StateFlow<SleepTimerUiState>
    val mfx: StateFlow<MfxUiState>

    /** 200 ms ticker while playing and subscribed (PLAY-25). */
    val positionMs: Flow<Long>

    /** Songs that did not play, for a message; only while the app listens. */
    val playbackErrors: Flow<PlaybackErrorUi> get() = emptyFlow()

    // PLAY-02 load & play
    fun playSong(song: Song, list: List<Song>, playlistId: String? = null)
    /** [playSong] from [positionMs] into the song. */
    fun playSongFrom(song: Song, list: List<Song>, positionMs: Long) = playSong(song, list)
    fun playShuffled(list: List<Song>, playlistId: String? = null)

    // PLAY-03/04
    fun setShuffle(enabled: Boolean)
    fun toggleShuffle()
    fun cycleRepeat()
    /** Repeats like this for the moment (the alarm); what the user chose stays remembered. */
    fun setRepeatForNow(mode: RepeatMode) {}

    // PLAY-05 play next / add to queue
    fun playNext(songs: List<Song>)
    fun addToQueue(songs: List<Song>)

    // PLAY-06 remove / reorder
    fun removeFromQueue(entryUid: Long)
    /** Moves an entry right behind [aboveUid], or to the top when that is null. */
    fun moveQueueItem(entryUid: Long, aboveUid: Long?)
    /** Undo of a remove: insert [songId] at play-order position [logicalIndex]. */
    fun insertQueueItem(songId: Long, logicalIndex: Int)
    fun skipToQueueItem(entryUid: Long)
    /** Removes all entries after the current song (keeps the current song playing; undoable via [restorePreviousQueue]). */
    fun clearUpcomingQueue() {}
    /** Restores the queue snapshot captured before the last clear or replace. */
    fun restorePreviousQueue() {}

    // PLAY-07/09 transport
    fun play()
    fun pause()
    fun togglePlayPause()
    fun skipToNext()
    fun skipToPrevious()
    fun seekTo(positionMs: Long)
    fun seekBy(deltaMs: Long)

    // PLAY-11 user volume
    fun setUserVolume(volume: Float)

    /**
     * The wake-up alarm rings through the player: it plays as an alarm, at the phone's alarm volume and allowed in
     * the background on Android 17, until this is called with false.
     */
    fun setAlarmSound(enabled: Boolean) {}

    // PLAY-12..16 effects
    fun setCustomSpeed(speed: Float)
    fun setCustomPitch(pitch: Float)
    fun setMfxPreset(preset: MfxPreset)
    fun setBassBoost(enabled: Boolean)
    fun setWarmth(enabled: Boolean)
    fun setLoFi(enabled: Boolean)
    fun setCustomEqEnabled(enabled: Boolean)
    fun setCustomEqBandGain(band: Int, gain: Float)
    fun applyEqPreset(preset: EqPreset)
    /** Of the queue, or of the current song when it plays with its own ([MfxUiState.songEffects]); then for this turn only. */
    fun resetAllEffects()

    // PLAY-33 effects saved for one song
    /** Saves what [songId], the current song, plays with now: it plays with that from now on, in every queue. */
    fun saveSongEffects(songId: Long) {}
    /** [songId] plays with the effects of the queue again. */
    fun resetSongEffects(songId: Long) {}
    /** Jam host: false plays every song with the effects of the queue until it is called with true. */
    fun allowSongEffects(allowed: Boolean) {}

    // PLAY-21 close player (+ undo for mini-player swipe)
    fun closePlayer()
    fun undoClosePlayer()

    // PLAY-26 sleep timer
    /** [durationMs] 0 with [finishSong] = stop after the current song; both = count down, then finish that song. */
    fun startSleepTimer(durationMs: Long, finishSong: Boolean, fadeSeconds: Int)
    /** Stop at the end of the [count]th song, counting the current one (see `SleepTimerEvent.StartTracks`). */
    fun startSleepTimerTracks(count: Int, fadeSeconds: Int)
    /** Extends the running timer: by [deltaMs] for a countdown, by one song in track-count mode. */
    fun extendSleepTimer(deltaMs: Long)
    fun cancelSleepTimer()

    // Jam (synchronized playback over the LAN)
    /** The player's position right now in ms (main thread); 0 when nothing is loaded. */
    fun currentPositionMs(): Long

    /** The loaded queue and position, kept by a Jam guest to bring back afterwards; null when nothing is loaded. */
    fun queueSnapshot(): QueueSnapshot?

    /**
     * Jam guest: plays [songs] (only songs this phone has) from [index] at [positionMs], or paused when
     * [playWhenReady] is false. While mirroring, nothing is persisted (the saved session stays the guest's own
     * queue), repeat is off (one when [repeatOne]: the host repeats its song), playback runs at normal speed and pitch, and local skips are ignored. When the song at
     * [index] is the one already playing it keeps playing without a gap; [positionMs] is then ignored.
     */
    fun setMirrorQueue(songs: List<Song>, index: Int, positionMs: Long, playWhenReady: Boolean, repeatOne: Boolean = false)

    /** Jam guest: plays at the host's [speed] and [pitch] while mirroring (a later call replaces it; 1 and 1 = normal). */
    fun setMirrorRate(speed: Float, pitch: Float)

    /** Ends the Jam mirror: [snapshot] comes back paused (null leaves an empty queue) and persistence resumes. */
    fun endMirror(snapshot: QueueSnapshot?)

    // A–B section repeat (clears automatically on song change or Jam mirror)
    fun setAbLoopA(positionMs: Long? = null) {}
    fun setAbLoopB(positionMs: Long? = null) {}
    fun setAbLoopRange(startMs: Long, endMs: Long) {}
    fun clearAbLoop() {}

    /**
     * D-121: called right before a tag write rewrites [songId]'s file in place. When that song is the loaded one, it
     * is paused and the player is stopped (its file closed, so the truncate-and-write can't feed the decoder half a
     * file) and the returned hold says how to bring it back; otherwise nothing happens and null comes back.
     */
    suspend fun releaseForFileWrite(songId: Long): FileWriteHold? = null

    /** Prepares the song released by [releaseForFileWrite] again at its position, playing if it was. */
    fun resumeAfterFileWrite(hold: FileWriteHold) {}
}

/**
 * A song that could not be played: skipped, or the end of playback ([stopped]), then maybe after [several] in a row.
 * [title] is null for a song that left the library.
 */
data class PlaybackErrorUi(val title: String?, val stopped: Boolean, val several: Boolean)

/** What [PlaybackConnection.releaseForFileWrite] stopped: the position and whether it was playing. */
data class FileWriteHold(val positionMs: Long, val playWhenReady: Boolean)

/** Runs [block] (a tag write to [songId]'s file) with that song released from the player, then re-prepares it. */
suspend fun <T> PlaybackConnection?.whileFileReleased(songId: Long, block: suspend () -> T): T {
    val hold = this?.let { runCatching { it.releaseForFileWrite(songId) }.getOrNull() }
    try {
        return block()
    } finally {
        if (hold != null) runCatching { this?.resumeAfterFileWrite(hold) }
    }
}

/** A queue with its position, as [PlaybackConnection.queueSnapshot] returns it. */
data class QueueSnapshot(val queue: QueueState, val positionMs: Long)

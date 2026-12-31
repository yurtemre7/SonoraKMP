package de.yurtemre.sonora.playback.api

import de.yurtemre.sonora.shared.audio.AbLoopState
import de.yurtemre.sonora.shared.model.EqMode
import de.yurtemre.sonora.shared.model.MfxPreset
import de.yurtemre.sonora.shared.model.RepeatMode
import de.yurtemre.sonora.shared.model.Song

/** Transport/now-playing state (PLAY-01..11, PLAY-25). Position is a separate flow. */
data class PlayerUiState(
    val isConnected: Boolean = false,
    val currentSong: Song? = null,
    /** Entry uid of the current queue item (`q:<uid>` media id). */
    val currentEntryUid: Long? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    /** Playback is wanted, also while buffering; a paused song can buffer too (after a seek). */
    val playWhenReady: Boolean = false,
    /** Queue ended with repeat off (mini player shows replay icon). */
    val isCompleted: Boolean = false,
    /** Playback stopped because nothing in the queue could be played. */
    val hasError: Boolean = false,
    /** Effective duration = round(rawMs / speed) (PLAY-13). */
    val durationMs: Long = 0,
    val repeat: RepeatMode = RepeatMode.Off,
    val isShuffled: Boolean = false,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    /** In-app user volume 0..1 (PLAY-11). */
    val userVolume: Float = 1f,
    val playlistContext: String? = null,
    /**
     * Bumped each time the service paused playback by itself for the audio route: headphones unplugged (becoming
     * noisy) or audio focus lost for good. A Jam guest then stays paused until the user resumes.
     */
    val systemPauseId: Long = 0,
    /**
     * Another app has the audio for a moment (a call, a voice message, an assistant): nothing is heard, and playback
     * may go on when it ends. A Jam guest then goes back to where the host is.
     */
    val interrupted: Boolean = false,
    /**
     * Start of the current item's cue clip in the file (0 = whole file). The reported position is relative to it, so
     * the position in the file is `clipStartMs + position` (cue editor, D-82).
     */
    val clipStartMs: Long = 0,
    /** Active or pending A–B section repeat for the current song, or null when off. */
    val abLoop: AbLoopState? = null,
) {
    /** Audible, or about to be once buffering ends. */
    val isPlayingOrAboutTo: Boolean get() = isPlaying || (isBuffering && playWhenReady)
}

data class QueueItemUi(val entryUid: Long, val song: Song)

/** Queue view (PLAY-02..06). */
data class QueueUiState(
    val items: List<QueueItemUi> = emptyList(),
    val currentIndex: Int = -1,
    val isShuffled: Boolean = false,
    val playlistContext: String? = null,
    /** True when a previous queue snapshot is available to restore (after clear or replace). */
    val canUndoQueueChange: Boolean = false,
) {
    val isEmpty: Boolean get() = items.isEmpty()
}

/** Sleep timer (PLAY-26/27). */
sealed interface SleepTimerUiState {
    data object Inactive : SleepTimerUiState

    data class Countdown(
        val remainingMs: Long,
        val totalMs: Long,
        val fadeSeconds: Int,
        val isFading: Boolean,
        /** When the countdown ends, the current song plays to its end before stopping. */
        val finishSong: Boolean = false,
    ) : SleepTimerUiState

    data class FinishSong(val fadeSeconds: Int, val isFading: Boolean) : SleepTimerUiState

    /** Stop after a number of songs; [remaining] counts the current song (the last one is then finished as [FinishSong]). */
    data class Tracks(val remaining: Int, val fadeSeconds: Int) : SleepTimerUiState
}

/** Where the effects of the current song come from (PLAY-33). */
enum class SongEffectsStatus {
    /** Nothing is saved for it: the effects of the queue. */
    None,
    /** Its saved ones. */
    Saved,
    /** Its saved ones with changes that are not saved: gone when the song is over. */
    Changed,
    /** It has saved ones, but the queue has effects of its own and those win. */
    QueueWins,
    /** Like [QueueWins], and what the queue plays is exactly what is saved. */
    SameAsQueue,
    /** It has saved ones, but this phone hosts a Jam that leaves them out. */
    OffInJam,
}

/** Speed/pitch/EQ effects (PLAY-12..16). */
data class MfxUiState(
    val preset: MfxPreset = MfxPreset.entries.first { it.isNormal },
    /** Custom speed [0.5, 2.0]; disabled while a non-normal preset is active. */
    val customSpeed: Float = 1f,
    /** Custom pitch [0.5, 2.0]; disabled while a non-normal preset is active. */
    val customPitch: Float = 1f,
    val bassBoost: Boolean = false,
    val warmth: Boolean = false,
    val loFi: Boolean = false,
    val customEqEnabled: Boolean = false,
    val customEqGains: List<Float> = emptyList(),
    val eqBandCenterHz: List<Int> = emptyList(),
    val eqMinLevelMb: Int = 0,
    val eqMaxLevelMb: Int = 0,
    val isEqAvailable: Boolean = false,
    val activeEqMode: EqMode = EqMode.Off,
    val songEffects: SongEffectsStatus = SongEffectsStatus.None,
) {
    val effectiveSpeed: Float get() = if (preset.isNormal) customSpeed else preset.speed
    val effectivePitch: Float get() = if (preset.isNormal) customPitch else preset.pitch
    val isCustomSpeedEnabled: Boolean get() = preset.isNormal
    val isCustomPitchEnabled: Boolean get() = preset.isNormal
    /** Playback runs at a speed other than 1×. */
    val isSpeedChanged: Boolean get() = kotlin.math.abs(effectiveSpeed - 1f) >= MFX_EPSILON
    /** Anything audible is applied: speed, pitch or an EQ effect (now playing indicator). */
    val isActive: Boolean
        get() = isSpeedChanged || kotlin.math.abs(effectivePitch - 1f) >= MFX_EPSILON || activeEqMode != EqMode.Off

    private companion object {
        /** Slider values land near, not exactly on, 1.0. */
        const val MFX_EPSILON = 0.005f
    }
}

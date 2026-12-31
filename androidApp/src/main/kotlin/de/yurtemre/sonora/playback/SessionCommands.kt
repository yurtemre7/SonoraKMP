package de.yurtemre.sonora.playback

import android.os.Bundle
import androidx.media3.session.SessionCommand
import de.yurtemre.sonora.playback.api.PlayerUiState
import de.yurtemre.sonora.playback.api.SleepTimerUiState
import de.yurtemre.sonora.shared.audio.AbLoopState
import de.yurtemre.sonora.shared.model.QueueState
import kotlinx.serialization.json.Json

/** Custom session commands (PLAY-02..16, 21, 26) and the session-extras codec shared by service and controller. */
object SessionCommands {
    private const val P = "de.yurtemre.sonora.cmd."
    const val SET_QUEUE = P + "SET_QUEUE"
    const val RESTORE_QUEUE = P + "RESTORE_QUEUE"
    const val PLAY_NEXT = P + "PLAY_NEXT"
    const val ADD_TO_QUEUE = P + "ADD_TO_QUEUE"
    const val REMOVE = P + "REMOVE"
    const val MOVE = P + "MOVE"
    const val INSERT_AT = P + "INSERT_AT"
    const val CLEAR_UPCOMING = P + "CLEAR_UPCOMING"
    const val SKIP_TO = P + "SKIP_TO"
    const val SET_SHUFFLE = P + "SET_SHUFFLE"
    const val TOGGLE_SHUFFLE = P + "TOGGLE_SHUFFLE"
    const val CYCLE_REPEAT = P + "CYCLE_REPEAT"
    /** A repeat mode for the moment: not remembered as the user's choice (the alarm). */
    const val SET_REPEAT = P + "SET_REPEAT"
    const val SKIP_NEXT = P + "SKIP_NEXT"
    const val SKIP_PREVIOUS = P + "SKIP_PREVIOUS"
    const val SET_VOLUME = P + "SET_VOLUME"
    const val SET_ALARM_SOUND = P + "SET_ALARM_SOUND"
    const val SET_SPEED = P + "SET_SPEED"
    const val SET_PITCH = P + "SET_PITCH"
    const val SET_MFX_PRESET = P + "SET_MFX_PRESET"
    const val SET_BASS_BOOST = P + "SET_BASS_BOOST"
    const val SET_WARMTH = P + "SET_WARMTH"
    const val SET_LOFI = P + "SET_LOFI"
    const val SET_CUSTOM_EQ = P + "SET_CUSTOM_EQ"
    const val SET_EQ_BAND = P + "SET_EQ_BAND"
    const val APPLY_EQ_PRESET = P + "APPLY_EQ_PRESET"
    const val RESET_EFFECTS = P + "RESET_EFFECTS"
    const val SAVE_SONG_EFFECTS = P + "SAVE_SONG_EFFECTS"
    const val RESET_SONG_EFFECTS = P + "RESET_SONG_EFFECTS"
    const val SLEEP_START = P + "SLEEP_START"
    const val SLEEP_START_TRACKS = P + "SLEEP_START_TRACKS"
    const val SLEEP_EXTEND = P + "SLEEP_EXTEND"
    const val SLEEP_STOP = P + "SLEEP_STOP"
    const val CLOSE_PLAYER = P + "CLOSE_PLAYER"
    const val TOGGLE_FAVORITE = P + "TOGGLE_FAVORITE"
    const val SET_MIRROR = P + "SET_MIRROR"
    const val END_MIRROR = P + "END_MIRROR"
    const val SET_MIRROR_RATE = P + "SET_MIRROR_RATE"
    const val AB_LOOP_SET_A = P + "AB_LOOP_SET_A"
    const val AB_LOOP_SET_B = P + "AB_LOOP_SET_B"
    const val AB_LOOP_SET_RANGE = P + "AB_LOOP_SET_RANGE"
    const val AB_LOOP_CLEAR = P + "AB_LOOP_CLEAR"

    val ALL = listOf(
        SET_QUEUE, RESTORE_QUEUE, PLAY_NEXT, ADD_TO_QUEUE, REMOVE, MOVE, INSERT_AT, CLEAR_UPCOMING, SKIP_TO, SET_SHUFFLE, TOGGLE_SHUFFLE,
        CYCLE_REPEAT, SET_REPEAT, SKIP_NEXT, SKIP_PREVIOUS, SET_VOLUME, SET_ALARM_SOUND, SET_SPEED, SET_PITCH, SET_MFX_PRESET, SET_BASS_BOOST, SET_WARMTH,
        SET_LOFI, SET_CUSTOM_EQ, SET_EQ_BAND, APPLY_EQ_PRESET, RESET_EFFECTS, SAVE_SONG_EFFECTS, RESET_SONG_EFFECTS, SLEEP_START, SLEEP_START_TRACKS, SLEEP_EXTEND,
        SLEEP_STOP, CLOSE_PLAYER, TOGGLE_FAVORITE, SET_MIRROR, END_MIRROR,
        SET_MIRROR_RATE, AB_LOOP_SET_A, AB_LOOP_SET_B, AB_LOOP_SET_RANGE, AB_LOOP_CLEAR,
    )

    fun command(action: String) = SessionCommand(action, Bundle.EMPTY)

    // Argument keys
    const val ARG_IDS = "ids"
    const val ARG_START_SONG = "startSong"
    const val ARG_PLAYLIST = "playlist"
    const val ARG_SHUFFLE = "shuffle"
    const val ARG_UID = "uid"
    const val ARG_ABOVE = "above"
    const val ARG_TO = "to"
    const val ARG_SONG = "song"
    const val ARG_ENABLED = "enabled"
    const val ARG_VALUE = "value"
    const val ARG_PITCH = "pitch"
    const val ARG_NAME = "name"
    const val ARG_BAND = "band"
    const val ARG_SECONDS = "seconds"
    const val ARG_FINISH_SONG = "finishSong"
    const val ARG_FADE = "fade"
    const val ARG_COUNT = "count"
    const val ARG_QUEUE_JSON = "queueJson"
    const val ARG_POSITION = "position"
    const val ARG_INDEX = "index"
    const val ARG_PLAY = "play"
    const val ARG_REPEAT_ONE = "repeatOne"
    const val ARG_START_MS = "startMs"
    const val ARG_END_MS = "endMs"

    // Session extras keys
    private const val X_SLEEP_KIND = "x.sleep.kind"
    private const val X_SLEEP_REMAINING = "x.sleep.remaining"
    private const val X_SLEEP_TOTAL = "x.sleep.total"
    private const val X_SLEEP_FADE = "x.sleep.fade"
    private const val X_SLEEP_FADING = "x.sleep.fading"
    private const val X_SLEEP_FINISH = "x.sleep.finish"
    private const val X_SLEEP_TRACKS = "x.sleep.tracks"
    private const val X_EQ_SUPPORTED = "x.eq.supported"
    private const val X_EQ_CENTERS = "x.eq.centers"
    private const val X_EQ_MIN = "x.eq.min"
    private const val X_EQ_MAX = "x.eq.max"
    private const val X_PARAMETRIC_EQ_ACTIVE = "x.eq.parametric"
    private const val X_ERR_ID = "x.err.id"
    private const val X_ERR_SONG = "x.err.song"
    private const val X_ERR_CODE = "x.err.code"
    private const val X_ERR_STOPPED = "x.err.stopped"
    private const val X_ERR_IN_A_ROW = "x.err.inARow"
    private const val X_SYSTEM_PAUSE = "x.pause.system"
    private const val X_INTERRUPTED = "x.interrupted"
    private const val X_AB_SONG = "x.ab.song"
    private const val X_AB_START = "x.ab.start"
    private const val X_AB_END = "x.ab.end"

    private val json = Json { ignoreUnknownKeys = true }

    fun encodeQueue(s: QueueState): String = json.encodeToString(QueueState.serializer(), s)
    fun decodeQueue(s: String?): QueueState? =
        s?.let { runCatching { json.decodeFromString(QueueState.serializer(), it) }.getOrNull() }

    /** Small session state only; the queue goes through [QueueStateBus]. */
    data class Extras(
        val sleep: SleepTimerUiState = SleepTimerUiState.Inactive,
        val eqSupported: Boolean = false,
        val eq: AudioEffects.EqInfo? = null,
        /** Last unplayable-item event; a new [PlaybackErrorEvent.id] means "show once". */
        val playbackError: PlaybackErrorEvent? = null,
        /** Count of pauses the service made for the audio route ([PlayerUiState.systemPauseId]). */
        val systemPauseId: Long = 0,
        /** Effective parametric EQ state from the resolved audio settings (including output profile overrides). */
        val parametricEqActive: Boolean = false,
        /** Active or pending A–B section repeat, or null when off. */
        val abLoop: AbLoopState? = null,
        /** Another app has the audio for a moment ([PlayerUiState.interrupted]). */
        val interrupted: Boolean = false,
    )

    /**
     * One-shot playback error: [songId] failed ([errorCode] = Media3 `PlaybackException` code).
     * [stopped] = every item in the loaded window failed, so playback stopped instead of skipping.
     * [inARow] = how many items failed since something last played, this one included.
     */
    data class PlaybackErrorEvent(val id: Long, val songId: Long?, val errorCode: Int, val stopped: Boolean, val inARow: Int = 1)

    fun toBundle(e: Extras): Bundle = Bundle().apply {
        e.playbackError?.let { err ->
            putLong(X_ERR_ID, err.id); err.songId?.let { putLong(X_ERR_SONG, it) }
            putInt(X_ERR_CODE, err.errorCode); putBoolean(X_ERR_STOPPED, err.stopped)
            putInt(X_ERR_IN_A_ROW, err.inARow)
        }
        when (val s = e.sleep) {
            SleepTimerUiState.Inactive -> putInt(X_SLEEP_KIND, 0)
            is SleepTimerUiState.Countdown -> {
                putInt(X_SLEEP_KIND, 1)
                putLong(X_SLEEP_REMAINING, s.remainingMs); putLong(X_SLEEP_TOTAL, s.totalMs)
                putInt(X_SLEEP_FADE, s.fadeSeconds); putBoolean(X_SLEEP_FADING, s.isFading)
                putBoolean(X_SLEEP_FINISH, s.finishSong)
            }
            is SleepTimerUiState.FinishSong -> {
                putInt(X_SLEEP_KIND, 2)
                putInt(X_SLEEP_FADE, s.fadeSeconds); putBoolean(X_SLEEP_FADING, s.isFading)
            }
            is SleepTimerUiState.Tracks -> {
                putInt(X_SLEEP_KIND, 3)
                putInt(X_SLEEP_TRACKS, s.remaining); putInt(X_SLEEP_FADE, s.fadeSeconds)
            }
        }
        putLong(X_SYSTEM_PAUSE, e.systemPauseId)
        putBoolean(X_INTERRUPTED, e.interrupted)
        putBoolean(X_EQ_SUPPORTED, e.eqSupported)
        putBoolean(X_PARAMETRIC_EQ_ACTIVE, e.parametricEqActive)
        e.eq?.let {
            putIntArray(X_EQ_CENTERS, it.centersHz.toIntArray()); putInt(X_EQ_MIN, it.minMb); putInt(X_EQ_MAX, it.maxMb)
        }
        e.abLoop?.let { loop ->
            putLong(X_AB_SONG, loop.songId)
            putLong(X_AB_START, loop.startMs)
            loop.endMs?.let { putLong(X_AB_END, it) }
        }
    }

    fun fromBundle(b: Bundle): Extras {
        val sleep = when (b.getInt(X_SLEEP_KIND, 0)) {
            1 -> SleepTimerUiState.Countdown(
                b.getLong(X_SLEEP_REMAINING), b.getLong(X_SLEEP_TOTAL), b.getInt(X_SLEEP_FADE), b.getBoolean(X_SLEEP_FADING), b.getBoolean(X_SLEEP_FINISH),
            )
            2 -> SleepTimerUiState.FinishSong(b.getInt(X_SLEEP_FADE), b.getBoolean(X_SLEEP_FADING))
            3 -> SleepTimerUiState.Tracks(b.getInt(X_SLEEP_TRACKS), b.getInt(X_SLEEP_FADE))
            else -> SleepTimerUiState.Inactive
        }
        val eq = b.getIntArray(X_EQ_CENTERS)?.let { AudioEffects.EqInfo(it.toList(), b.getInt(X_EQ_MIN), b.getInt(X_EQ_MAX)) }
        val err = if (b.containsKey(X_ERR_ID)) PlaybackErrorEvent(
            b.getLong(X_ERR_ID), if (b.containsKey(X_ERR_SONG)) b.getLong(X_ERR_SONG) else null,
            b.getInt(X_ERR_CODE), b.getBoolean(X_ERR_STOPPED), b.getInt(X_ERR_IN_A_ROW, 1),
        ) else null
        val abLoop = if (b.containsKey(X_AB_SONG)) AbLoopState(
            songId = b.getLong(X_AB_SONG),
            startMs = b.getLong(X_AB_START, 0L),
            endMs = if (b.containsKey(X_AB_END)) b.getLong(X_AB_END) else null,
        ) else null
        return Extras(
            sleep, b.getBoolean(X_EQ_SUPPORTED), eq, err, b.getLong(X_SYSTEM_PAUSE, 0L),
            b.getBoolean(X_PARAMETRIC_EQ_ACTIVE), abLoop, b.getBoolean(X_INTERRUPTED),
        )
    }
}

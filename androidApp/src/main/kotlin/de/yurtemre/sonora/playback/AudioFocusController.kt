package de.yurtemre.sonora.playback

import android.content.Context
import android.media.AudioManager
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioFocusRequestCompat
import androidx.media3.common.audio.AudioManagerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import de.yurtemre.sonora.shared.model.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * PLAY-17. `pause_on_duck=false` → Media3 handles focus (system ducks). `true` → custom focus with
 * willPauseWhenDucked: pause on any transient loss/duck, resume on gain if we paused; permanent loss pauses.
 *
 * While the wake-up alarm rings ([setAlarm]) the player plays as an alarm, with custom focus whatever the setting: it
 * plays without focus too (during a call the system refuses it), and what played before goes on afterwards.
 */
@OptIn(UnstableApi::class)
class AudioFocusController(
    context: Context,
    private val player: ExoPlayer,
    private val settings: Flow<AppSettings>,
    private val scope: CoroutineScope,
    /** Pause without fade (cancels any active transport fade). */
    private val pause: () -> Unit = { player.pause() },
    /** Resume on focus gain (e.g. faded play). */
    private val resume: () -> Unit = { player.play() },
    /** False when auto-resume on focus gain must be suppressed (e.g. Jam guest mirroring). */
    private val canResume: () -> Boolean = { true },
    /** Called after a pause for a permanent focus loss (custom focus mode): a Jam guest stays paused. */
    private val onPermanentLoss: () -> Unit = {},
    /** [pausedByFocus] changed. */
    private val onPausedByFocusChanged: () -> Unit = {},
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attrs get() = if (alarm) ALARM else MEDIA
    private var alarm = false
    private var pauseOnDuck: Boolean? = null
    private var custom = false
    private var request: AudioFocusRequestCompat? = null
    internal var hasFocus = false
        private set
    /** Paused for another app that has the audio for a moment (custom focus mode). */
    internal var pausedByFocus = false
        private set(value) {
            if (field == value) return
            field = value
            onPausedByFocusChanged()
        }
    private var job: Job? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change -> onFocusChange(change) }

    internal fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                if (pausedByFocus) {
                    pausedByFocus = false
                    if (canResume()) resume() else abandon()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (alarm && change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) return // the system ducks
                hasFocus = false
                if (player.isPlaying || player.playWhenReady) {
                    pausedByFocus = true
                    pause()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasFocus = false
                pause()
                onPermanentLoss() // before the moment counts as over, or a Jam guest would start again
                abandon()
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!custom) return
            if (playWhenReady) {
                pausedByFocus = false
                requestFocus()
            } else if (!pausedByFocus) {
                abandon()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (!custom) return
            if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) {
                abandon()
            } else if (player.playWhenReady) {
                requestFocus() // "play" stays on when a queue ends: the next song starts without a change of it
            }
        }
    }

    fun start() {
        if (job != null) return
        player.addListener(playerListener)
        job = scope.launch {
            settings.map { it.pauseOnDuck }.distinctUntilChanged().collect { pauseOnDuck = it; apply() }
        }
    }

    fun stop() {
        job?.cancel(); job = null
        player.removeListener(playerListener)
        abandon()
    }

    /** The wake-up alarm starts or stops ringing through the player. */
    fun setAlarm(enabled: Boolean) {
        if (alarm == enabled) return
        alarm = enabled
        apply()
    }

    private fun apply() {
        custom = alarm || pauseOnDuck == true
        abandon() // a request carries its attributes
        player.setAudioAttributes(attrs, !custom)
        if (custom && player.playWhenReady && player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED) {
            requestFocus()
        }
    }

    private fun requestFocus() {
        if (hasFocus) return
        val req = request ?: AudioFocusRequestCompat.Builder(
            if (alarm) AudioManagerCompat.AUDIOFOCUS_GAIN_TRANSIENT else AudioManagerCompat.AUDIOFOCUS_GAIN,
        )
            .setAudioAttributes(attrs)
            .setWillPauseWhenDucked(!alarm)
            .setOnAudioFocusChangeListener(focusListener)
            .build().also { request = it }
        hasFocus = AudioManagerCompat.requestAudioFocus(audioManager, req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!hasFocus && !alarm) pause()
    }

    private fun abandon() {
        request?.let { AudioManagerCompat.abandonAudioFocusRequest(audioManager, it) }
        request = null; hasFocus = false; pausedByFocus = false
    }

    private companion object {
        val MEDIA: AudioAttributes = attributes(C.USAGE_MEDIA)
        val ALARM: AudioAttributes = attributes(C.USAGE_ALARM)

        fun attributes(usage: Int): AudioAttributes =
            AudioAttributes.Builder().setUsage(usage).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
    }
}

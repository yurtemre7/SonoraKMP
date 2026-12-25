package de.yurtemre.sonora.playback

import androidx.media3.common.C
import androidx.media3.common.Player
import de.yurtemre.sonora.shared.audio.TransitionFade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * "Fade between songs": while enabled, follows the player position and sets [VolumeComposer.transition] from
 * [TransitionFade] (fade in at the start of a song, fade out at the end when another one follows). Runs on [scope]'s
 * thread, which must be the player's application thread. Off = the factor stays 1.0 and no timer runs. Between the two
 * fades the volume stays as it is, so it sleeps there until the next one is due; anything that moves that moment (a seek,
 * another song, speed, a changed queue or repeat mode) wakes it to work it out again.
 */
class TransitionFader(
    private val player: Player,
    private val volumes: VolumeComposer,
    private val scope: CoroutineScope,
) {
    private var fadeMs = 0L
    private var job: Job? = null
    private var listening = false

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = syncLoop()

        // Not for every event: the fader's own volume steps are events too.
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_TIMELINE_CHANGED, // the queue, or the length of the song is known now
                    Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                )
            ) syncLoop()
        }
    }

    /** True while the overlapping crossfade owns [VolumeComposer.transition]; ticks then leave it alone. */
    var suspended = false
        set(value) {
            if (field == value) return
            field = value
            syncLoop()
        }

    internal val isPolling: Boolean get() = job?.isActive == true

    /** 0 turns the fade off. */
    fun setFadeSeconds(seconds: Int) {
        fadeMs = seconds.coerceAtLeast(0) * 1000L
        if (fadeMs == 0L) {
            if (listening) { player.removeListener(listener); listening = false }
            job?.cancel(); job = null
            volumes.transition = 1.0
        } else {
            if (!listening) { player.addListener(listener); listening = true }
            syncLoop()
        }
    }

    fun stop() {
        if (listening) { player.removeListener(listener); listening = false }
        job?.cancel(); job = null
        volumes.transition = 1.0
    }

    private fun syncLoop() {
        val shouldRun = fadeMs > 0L && !suspended && player.isPlaying
        if (shouldRun) {
            job?.cancel()
            job = scope.launch {
                while (isActive) {
                    update()
                    delay(untilNextStepMs())
                }
            }
        } else {
            job?.cancel(); job = null
            if (!suspended && fadeMs > 0L) update()
        }
    }

    private fun update() {
        if (suspended) return
        val duration = player.duration
        if (duration == C.TIME_UNSET || duration <= 0L) { volumes.transition = 1.0; return }
        volumes.transition = TransitionFade.gain(player.currentPosition, duration, fadeMs, isFollowed())
    }

    private fun untilNextStepMs(): Long {
        val steadyMs = TransitionFade.steadyForMs(player.currentPosition, player.duration, fadeMs, isFollowed()) ?: return MAX_SLEEP_MS
        return (steadyMs / player.playbackParameters.speed).toLong().coerceIn(TICK_MS, MAX_SLEEP_MS)
    }

    private fun isFollowed() = player.hasNextMediaItem() || player.repeatMode != Player.REPEAT_MODE_OFF

    private companion object {
        const val TICK_MS = 100L

        /** The song's clock and the phone's drift apart a little: look again now and then, or a long song fades late. */
        const val MAX_SLEEP_MS = 10_000L
    }
}

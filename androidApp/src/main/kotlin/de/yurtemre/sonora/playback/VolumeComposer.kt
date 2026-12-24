package de.yurtemre.sonora.playback

import androidx.media3.common.Player
import de.yurtemre.sonora.shared.audio.ReplayGainMath

/**
 * Single writer of the player volume: user × fade × song-change fade, clamped to [0, 1] (PLAY-10). ReplayGain and the
 * preamp are applied by the audio chain's gain stage ([GainSchedule]), not here.
 * [fade] is the play/pause ramp, [transition] the "fade between songs" factor.
 */
class VolumeComposer(private val player: Player) {
    private var lastApplied = Float.NaN

    var userVolume: Double = 1.0
        set(value) { field = value.coerceIn(0.0, 1.0); apply() }
    var fade: Double = 1.0
        set(value) { field = value.coerceIn(0.0, 1.0); apply() }
    var transition: Double = 1.0
        set(value) { field = value.coerceIn(0.0, 1.0); apply() }
    /** Sleep-timer fade-out multiplier (1.0 when not fading); keeps [userVolume] untouched. */
    var sleepFade: Double = 1.0
        set(value) { field = value.coerceIn(0.0, 1.0); apply() }
    /** Output-profile ceiling on the user volume (1.0 = none, see OutputProfileController). */
    var volumeCap: Double = 1.0
        set(value) { field = value.coerceIn(0.0, 1.0); apply() }
    val effective: Double
        get() = ReplayGainMath.effectiveVolume(minOf(userVolume, volumeCap), fade * transition * sleepFade, 1.0)

    /** Volume of the outgoing song's own player during an overlap (CrossfadeController): [gain] is its part of the fade. */
    fun tail(gain: Float): Float = (minOf(userVolume, volumeCap) * fade * sleepFade * gain).toFloat().coerceIn(0f, 1f)

    fun apply() {
        val target = effective.toFloat()
        if (target == lastApplied) return
        lastApplied = target
        player.volume = target
    }
}

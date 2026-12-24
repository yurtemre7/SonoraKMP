package de.yurtemre.sonora.testing

import android.media.AudioTrack
import android.os.SystemClock
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAudioTrack

/**
 * Plays sound as fast as the test's clock runs. Robolectric's own output has played everything the moment it is
 * written: a song is a minute further within an instant, and the player can run dry and never recover.
 */
@Implements(AudioTrack::class)
class ClockedAudioTrack : ShadowAudioTrack() {
    @RealObject private lateinit var track: AudioTrack
    private var playedMs = 0L
    private var playingSince: Long? = null

    private fun hold() {
        playingSince?.let { playedMs += SystemClock.uptimeMillis() - it }
        playingSince = null
    }

    @Implementation override fun play() {
        super.play()
        if (playingSince == null) playingSince = SystemClock.uptimeMillis()
    }

    @Implementation fun pause() {
        hold()
        Shadow.directlyOn<Unit, AudioTrack>(track, AudioTrack::class.java, "pause")
    }

    @Implementation override fun flush() {
        super.flush()
        playedMs = 0
        if (playingSince != null) playingSince = SystemClock.uptimeMillis()
    }

    @Implementation override fun getPlaybackHeadPosition(): Int {
        val ms = playedMs + (playingSince?.let { SystemClock.uptimeMillis() - it } ?: 0)
        return minOf(super.getPlaybackHeadPosition().toLong(), ms * track.sampleRate / 1000).toInt()
    }
}

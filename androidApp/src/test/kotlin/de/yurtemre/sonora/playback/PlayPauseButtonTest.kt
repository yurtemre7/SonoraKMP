package de.yurtemre.sonora.playback

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

/** One tap on the widget's or the Quick Settings tile's play/pause button does what its icon says. */
class PlayPauseButtonTest {
    private val calls = mutableListOf<String>()

    private fun player(state: Int, playWhenReady: Boolean): Player =
        Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            when (method.name) {
                "getPlaybackState" -> state
                "getPlayWhenReady" -> playWhenReady
                "isCommandAvailable" -> true
                "getPlaybackSuppressionReason" -> Player.PLAYBACK_SUPPRESSION_REASON_NONE
                "getPlayerError" -> null
                else -> { calls += method.name; null }
            }
        } as Player

    private fun tap(state: Int, playWhenReady: Boolean): List<String> {
        calls.clear()
        player(state, playWhenReady).togglePlayPauseFromButton()
        return calls.toList()
    }

    @Test fun playingPauses() = assertEquals(listOf("pause"), tap(Player.STATE_READY, playWhenReady = true))
    @Test fun pausedPlays() = assertEquals(listOf("play"), tap(Player.STATE_READY, playWhenReady = false))

    /** The queue ended by itself: the player still wants to play, so a plain toggle would only pause it. */
    @Test fun afterTheEndOneTapStartsAgain() =
        assertEquals(listOf("seekToDefaultPosition", "play"), tap(Player.STATE_ENDED, playWhenReady = true))

    /** Playback stopped on an error: without prepare() play has no effect. */
    @Test fun afterAnErrorItPreparesAgain() = assertEquals(listOf("prepare", "play"), tap(Player.STATE_IDLE, playWhenReady = false))
}

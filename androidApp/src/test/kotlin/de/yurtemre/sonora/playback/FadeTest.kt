package de.yurtemre.sonora.playback

import androidx.annotation.OptIn as AndroidOptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.audio.FadeCurve
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@AndroidOptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class FadeTest {
    private lateinit var exo: ExoPlayer
    private val scope = TestScope(StandardTestDispatcher())
    private lateinit var player: SonoraForwardingPlayer

    @Before fun setUp() {
        exo = PlayerFactory.create(ApplicationProvider.getApplicationContext())
        player = SonoraForwardingPlayer(exo, scope)
    }

    @After fun tearDown() = exo.release()

    private fun step() { scope.advanceTimeBy(FadeCurve.STEP_MS); scope.runCurrent() }

    @Test fun fadeRampAndReverse() { fadeInRampFollowsCurveUnderVirtualTime(); playMidFadeOutReversesWithoutPausing() }

    private fun fadeInRampFollowsCurveUnderVirtualTime() {
        player.play()
        assertEquals(0f, exo.volume, 0f)
        FadeCurve.ramp(0.0, 1.0).forEach { expected ->
            step()
            assertEquals(expected.toFloat(), exo.volume, 1e-6f)
        }
        assertFalse(player.isFading)
        assertTrue(exo.playWhenReady)
    }

    private fun playMidFadeOutReversesWithoutPausing() {
        player.play(); repeat(FadeCurve.STEPS) { step() }
        player.pause(); repeat(10) { step() }
        val mid = exo.volume
        assertTrue(mid in 0.01f..0.99f)
        player.play()
        repeat(FadeCurve.STEPS) { step() }
        assertEquals(1f, exo.volume, 1e-6f)
        assertTrue(exo.playWhenReady)
    }

    @Test fun volumeComposition() { lowUserVolumeIsRestoredExactlyAfterFade(); volumeComposesUserAndFade() }

    private fun lowUserVolumeIsRestoredExactlyAfterFade() {
        player.volume = 0.04f
        player.play(); repeat(FadeCurve.STEPS) { step() }
        assertEquals(0.04f, exo.volume, 1e-6f)
        player.pause(); repeat(FadeCurve.STEPS) { step() }
        assertFalse(exo.playWhenReady)
        assertEquals(0.04f, player.volume, 1e-6f)
        assertEquals(0.04f, exo.volume, 1e-6f)
        player.play(); repeat(FadeCurve.STEPS) { step() }
        assertEquals(0.04f, exo.volume, 1e-6f)
    }

    private fun volumeComposesUserAndFade() {
        player.volume = 0.5f
        assertEquals(0.5f, exo.volume, 1e-6f)
        player.volumes.fade = 0.5
        assertEquals(0.25f, exo.volume, 1e-6f)
        player.volumes.fade = 1.0
        assertEquals(0.5f, exo.volume, 1e-6f)
    }

    @Test fun sleepFadeLeavesUserVolumeUntouchedAndResetsOnPauseCompleteOrCancel() {
        player.volume = 0.6f
        player.play(); repeat(FadeCurve.STEPS) { step() }
        player.volumes.sleepFade = 0.25
        assertEquals(0.6f, player.volume, 1e-6f)
        assertEquals(0.15f, exo.volume, 1e-6f)

        player.pause { player.volumes.sleepFade = 1.0 }
        repeat(FadeCurve.STEPS) { step() }
        assertFalse(exo.playWhenReady)
        assertEquals(1.0, player.volumes.sleepFade, 1e-6)
        assertEquals(0.6f, player.volume, 1e-6f)
        assertEquals(0.6f, exo.volume, 1e-6f)

        // Cancelling a sleep-timer pause mid-ramp via play() also resets sleepFade.
        player.play(); repeat(FadeCurve.STEPS) { step() }
        player.volumes.sleepFade = 0.2
        player.pause { player.volumes.sleepFade = 1.0 }
        repeat(5) { step() }
        player.play()
        repeat(FadeCurve.STEPS) { step() }
        assertEquals(1.0, player.volumes.sleepFade, 1e-6)
        assertEquals(0.6f, exo.volume, 1e-6f)
    }

    /** P-16: the end of the old song, on its own player, stayed loud while the sleep timer faded out. */
    @Test fun theTailOfACrossfadeFollowsTheSleepTimerToo() {
        player.volume = 0.5f
        assertEquals(0.25f, player.volumes.tail(0.5f), 1e-6f)
        player.volumes.sleepFade = 0.2
        assertEquals(0.05f, player.volumes.tail(0.5f), 1e-6f)
        player.volumes.volumeCap = 0.25
        assertEquals(0.025f, player.volumes.tail(0.5f), 1e-6f)
    }

    @Test fun volumeComposerSkipsRedundantPlayerVolumeWrites() {
        var writes = 0
        val spy = object : ForwardingPlayer(exo) {
            override fun setVolume(volume: Float) {
                writes++
                super.setVolume(volume)
            }
        }
        val vc = VolumeComposer(spy)
        vc.userVolume = 0.5
        assertEquals(1, writes)
        vc.userVolume = 0.5
        vc.apply()
        assertEquals(1, writes)
        vc.sleepFade = 0.5
        assertEquals(2, writes)
    }

    @Test fun transitionFaderPollsOnlyWhilePlayingAndNotSuspended() {
        var fakePlaying = false
        val listeners = mutableListOf<Player.Listener>()
        val fakePlayer = object : ForwardingPlayer(exo) {
            override fun isPlaying(): Boolean = fakePlaying
            override fun addListener(listener: Player.Listener) { listeners += listener }
            override fun removeListener(listener: Player.Listener) { listeners -= listener }
        }
        val fader = TransitionFader(fakePlayer, VolumeComposer(exo), scope)
        fader.setFadeSeconds(3)
        assertFalse(fader.isPolling)

        fakePlaying = true
        listeners.forEach { it.onIsPlayingChanged(true) }
        assertTrue(fader.isPolling)

        fader.suspended = true
        assertFalse(fader.isPolling)

        fader.suspended = false
        assertTrue(fader.isPolling)

        fakePlaying = false
        listeners.forEach { it.onIsPlayingChanged(false) }
        assertFalse(fader.isPolling)

        fakePlaying = true
        listeners.forEach { it.onIsPlayingChanged(true) }
        assertTrue(fader.isPolling)
        fader.setFadeSeconds(0)
        assertFalse(fader.isPolling)
        fader.stop()
    }
}

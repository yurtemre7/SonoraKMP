package de.yurtemre.sonora.playback

import android.app.Application
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Looper
import androidx.annotation.OptIn as AndroidOptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.model.AppSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@AndroidOptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AudioFocusControllerTest {
    private lateinit var exo: ExoPlayer
    private val scope = TestScope(StandardTestDispatcher())

    @Before fun setUp() {
        exo = PlayerFactory.create(ApplicationProvider.getApplicationContext())
    }

    @After fun tearDown() = exo.release()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test fun transientLossClearsHasFocusAndUserPauseAbandonsFocus() {
        var pauses = 0
        var resumes = 0
        var permanentLosses = 0
        var mirroring = false
        val settings = MutableStateFlow(AppSettings(pauseOnDuck = true))
        val controller = AudioFocusController(
            context = ApplicationProvider.getApplicationContext(),
            player = exo,
            settings = settings,
            scope = scope,
            pause = { pauses++; exo.pause() },
            resume = { resumes++; exo.play() },
            canResume = { !mirroring },
            onPermanentLoss = { permanentLosses++ },
        )
        controller.start()
        scope.runCurrent()

        exo.play()
        idle()
        assertTrue(controller.hasFocus)

        // Transient loss clears hasFocus and pauses without abandoning the focus request.
        controller.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        idle()
        assertFalse(controller.hasFocus)
        assertTrue(controller.pausedByFocus)
        assertEquals(1, pauses)

        // Focus gain resumes via callback when not mirroring.
        controller.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        idle()
        assertTrue(controller.hasFocus)
        assertFalse(controller.pausedByFocus)
        assertEquals(1, resumes)

        // Transient duck while mirroring does not auto-resume on gain and abandons focus.
        mirroring = true
        controller.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        idle()
        assertFalse(controller.hasFocus)
        assertTrue(controller.pausedByFocus)
        controller.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        idle()
        assertEquals(1, resumes)
        assertFalse(controller.hasFocus)

        // Manual play re-requests focus; manual pause abandons it.
        mirroring = false
        exo.play()
        idle()
        assertTrue(controller.hasFocus)
        exo.pause()
        idle()
        assertFalse(controller.hasFocus)

        // Permanent loss pauses, abandons, and notifies.
        exo.play()
        idle()
        assertTrue(controller.hasFocus)
        controller.onFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        idle()
        assertFalse(controller.hasFocus)
        assertEquals(1, permanentLosses)

        controller.stop()
    }

    /** P-12: the queue ended with "play" still on, then the next song was tapped. */
    @Test fun musicAfterTheEndOfAQueueAsksForFocusAgain() {
        val controller = alarmController(pauseOnDuck = true)
        exo.play()
        idle()
        assertTrue(controller.hasFocus)
        exo.prepare() // nothing left to play
        idle()
        assertEquals(Player.STATE_ENDED, exo.playbackState)
        assertFalse(controller.hasFocus)
        exo.setMediaItem(MediaItem.fromUri("file:///sdcard/next.mp3"))
        idle()
        assertTrue(controller.hasFocus)
        controller.stop()
    }

    private var pauses = 0
    private var permanentLosses = 0

    private fun alarmController(pauseOnDuck: Boolean) = AudioFocusController(
        ApplicationProvider.getApplicationContext(), exo, MutableStateFlow(AppSettings(pauseOnDuck = pauseOnDuck)), scope,
        pause = { pauses++; exo.pause() },
        onPermanentLoss = { permanentLosses++ },
    ).also { it.start(); scope.runCurrent() }

    private val audio get() =
        shadowOf(ApplicationProvider.getApplicationContext<Application>().getSystemService(AudioManager::class.java))

    @Test fun anAlarmAsksForFocusAsAnAlarmWhateverTheSetting() {
        for (pauseOnDuck in listOf(true, false)) {
            val controller = alarmController(pauseOnDuck)
            controller.setAlarm(true)
            exo.play()
            idle()
            assertTrue(controller.hasFocus)
            val request = audio.lastAudioFocusRequest.audioFocusRequest
            assertEquals(AudioAttributes.USAGE_ALARM, request.audioAttributes.usage)
            // Whatever played before goes on after the alarm.
            assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, request.focusGain)
            controller.setAlarm(false)
            assertEquals(C.USAGE_MEDIA, exo.audioAttributes.usage)
            exo.pause()
            idle()
            controller.stop()
        }
    }

    /** During a call the system says no. An alarm rings all the same. */
    @Test fun anAlarmPlaysWithoutFocusToo() {
        val controller = alarmController(pauseOnDuck = true)
        audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        controller.setAlarm(true)
        exo.play()
        idle()
        assertEquals(0, pauses)
        assertTrue(exo.playWhenReady)
        controller.stop()
    }

    @Test fun aNotificationDoesNotPauseAnAlarmButACallDoes() {
        val controller = alarmController(pauseOnDuck = true)
        controller.setAlarm(true)
        exo.play()
        idle()
        controller.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(0, pauses)
        controller.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        idle()
        assertEquals(1, pauses)
        controller.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        idle()
        assertTrue(exo.playWhenReady)
        controller.stop()
    }
}

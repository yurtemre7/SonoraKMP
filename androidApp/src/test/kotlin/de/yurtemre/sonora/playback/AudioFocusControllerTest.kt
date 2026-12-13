package de.yurtemre.sonora.playback

import android.app.Application
import android.media.AudioManager
import android.os.Looper
import androidx.annotation.OptIn as AndroidOptIn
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
}

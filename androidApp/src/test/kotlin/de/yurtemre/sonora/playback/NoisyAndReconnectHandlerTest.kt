package de.yurtemre.sonora.playback

import android.app.Application
import android.media.AudioDeviceInfo
import androidx.annotation.OptIn as AndroidOptIn
import androidx.media3.common.ForwardingPlayer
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
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@AndroidOptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NoisyAndReconnectHandlerTest {
    private lateinit var exo: ExoPlayer
    private val scope = TestScope(StandardTestDispatcher())

    @Before fun setUp() {
        exo = PlayerFactory.create(ApplicationProvider.getApplicationContext())
    }

    @After fun tearDown() = exo.release()

    @Test fun externalOutputAllowlistExcludesBuiltinAndNonOutputTypes() {
        assertTrue(NoisyAndReconnectHandler.isExternalOutputType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        assertTrue(NoisyAndReconnectHandler.isExternalOutputType(AudioDeviceInfo.TYPE_USB_HEADSET))
        assertTrue(NoisyAndReconnectHandler.isExternalOutputType(AudioDeviceInfo.TYPE_WIRED_HEADPHONES))
        assertTrue(NoisyAndReconnectHandler.isExternalOutputType(AudioDeviceInfo.TYPE_HDMI))

        assertFalse(NoisyAndReconnectHandler.isExternalOutputType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertFalse(NoisyAndReconnectHandler.isExternalOutputType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE))
        assertFalse(NoisyAndReconnectHandler.isExternalOutputType(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE))
        assertFalse(NoisyAndReconnectHandler.isExternalOutputType(AudioDeviceInfo.TYPE_TELEPHONY))
        assertFalse(NoisyAndReconnectHandler.isExternalOutputType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
    }

    @Test fun becomingNoisyWhileBufferingPausesImmediatelyAndIgnoresSafeSpeakerReconnect() {
        var fakePlayWhenReady = true
        var fakeState = Player.STATE_BUFFERING
        val fakePlayer = object : ForwardingPlayer(exo) {
            override fun isPlaying(): Boolean = false
            override fun getPlayWhenReady(): Boolean = fakePlayWhenReady
            override fun getPlaybackState(): Int = fakeState
        }
        var pauses = 0
        var resumes = 0
        var disconnectEvents = 0
        var mirroring = false
        val settings = MutableStateFlow(AppSettings(pauseOnDisconnect = true, resumeOnConnect = true))
        val handler = NoisyAndReconnectHandler(
            context = ApplicationProvider.getApplicationContext(),
            player = fakePlayer,
            settings = settings,
            scope = scope,
            pause = { pauses++; fakePlayWhenReady = false },
            resume = { resumes++; fakePlayWhenReady = true },
            canResume = { !mirroring },
            onPausedByDisconnect = { disconnectEvents++ },
        )
        handler.start()
        scope.runCurrent()

        // Unplugging while buffering pauses via callback and arms reconnect.
        handler.onBecomingNoisy()
        assertEquals(1, pauses)
        assertEquals(1, disconnectEvents)
        assertTrue(handler.wasPlayingBeforeDisconnect)

        // Android 11+ safe speaker or telephony must not trigger false speaker resume.
        handler.onDevicesAdded(listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE, AudioDeviceInfo.TYPE_TELEPHONY))
        assertEquals(0, resumes)
        assertTrue(handler.wasPlayingBeforeDisconnect)

        // While Jam mirroring is active, connecting BT clears the flag without resuming locally.
        mirroring = true
        handler.onDevicesAdded(listOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        assertEquals(0, resumes)
        assertFalse(handler.wasPlayingBeforeDisconnect)

        // When not mirroring, connecting wired headphones resumes.
        mirroring = false
        fakePlayWhenReady = true
        fakeState = Player.STATE_READY
        handler.onBecomingNoisy()
        assertTrue(handler.wasPlayingBeforeDisconnect)
        handler.onDevicesAdded(listOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES))
        assertEquals(1, resumes)
        assertFalse(handler.wasPlayingBeforeDisconnect)

        // STATE_ENDED with playWhenReady=true must not arm disconnect resume.
        fakePlayWhenReady = true
        fakeState = Player.STATE_ENDED
        handler.onBecomingNoisy()
        assertEquals(2, pauses)
        assertFalse(handler.wasPlayingBeforeDisconnect)

        handler.stop()
    }
}

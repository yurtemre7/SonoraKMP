package de.yurtemre.sonora.playback

import android.app.Application
import android.content.Intent
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.settings.PlaybackStateStore
import de.yurtemre.sonora.shared.settings.SavedPlaybackState
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.koin.java.KoinJavaComponent.get
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Play on a headset or in a car while the app is not running. Once the service is started it must play, or the
 * system crashes the app, so it may only start when there is something to go on with.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PlaybackButtonReceiverTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val store get() = get<PlaybackStateStore>(PlaybackStateStore::class.java)

    @Before fun setUp() = startTestKoin(app, listOf(testSong(1, "One")))
    @After fun tearDown() = stopKoin()

    private fun save(song: Long) = runBlocking { store.save(SavedPlaybackState(song, listOf(song), listOf(song), 5_000, false)) }

    /** Sends the button to whatever the manifest registers for it, and returns the service that starts. */
    private fun pressPlay(): String? {
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(app.packageName)
            .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
        app.packageManager.queryBroadcastReceivers(intent, 0).forEach {
            val receiver = Class.forName(it.activityInfo.name).getDeclaredConstructor().newInstance()
            (receiver as android.content.BroadcastReceiver).onReceive(app, intent)
        }
        return shadowOf(app).nextStartedService?.component?.className
    }

    @Test fun goesOnWithTheLastQueue() {
        save(song = 1)
        assertEquals(SonoraPlaybackService::class.java.name, pressPlay())
    }

    @Test fun nothingStartsWhenThePlayerWasClosed() {
        save(song = 1)
        runBlocking { store.clear() }
        assertNull(pressPlay())
    }

    @Test fun nothingStartsWhenTheLastSongIsNotRemembered() {
        save(song = 1)
        runBlocking { get<SettingsRepository>(SettingsRepository::class.java).setRestoreLastPlayedSong(false) }
        assertNull(pressPlay())
    }

    @Test fun nothingStartsWhenTheLastSongIsGone() {
        save(song = 99)
        assertNull(pressPlay())
    }
}

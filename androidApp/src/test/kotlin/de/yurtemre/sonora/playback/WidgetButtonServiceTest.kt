package de.yurtemre.sonora.playback

import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.settings.PlaybackStateStore
import de.yurtemre.sonora.shared.settings.SavedPlaybackState
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.widget.WidgetActions
import de.yurtemre.sonora.widget.WidgetState
import de.yurtemre.sonora.widget.WidgetStateStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.loadKoinModules
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.java.KoinJavaComponent.get
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config

/** Widget buttons tapped while the app is not running: the system crashes the app unless the service enters the foreground. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WidgetButtonServiceTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var controller: ServiceController<SonoraPlaybackService>
    private val service get() = shadowOf(controller.get())

    @Before fun setUp() {
        startTestKoin(app, songs = listOf(testSong(1, "One"), testSong(2, "Two")))
        loadKoinModules(module { single { QueueStateBus() }; single { DecoderInfoBus() } })
    }
    @After fun tearDown() {
        runCatching { controller.destroy() }
        stopKoin()
    }

    private fun tap(action: String) {
        controller = Robolectric.buildService(SonoraPlaybackService::class.java).create()
        // Not controller.startCommand: that also runs what follows, and a paused player leaves the foreground again.
        controller.get().onStartCommand(Intent(action), 0, 1)
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            assertTrue("timed out: $what", System.currentTimeMillis() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    /** The service stopped with this queue; the next one restores it. */
    private fun saveSession() = runBlocking {
        get<PlaybackStateStore>(PlaybackStateStore::class.java).save(SavedPlaybackState(1, listOf(1, 2), listOf(1, 2), 0, isShuffled = false))
    }

    private fun entersTheForeground(action: String) {
        saveSession()
        tap(action)
        assertNotNull("never entered the foreground", service.lastForegroundNotification)
        val queue = get<QueueStateBus>(QueueStateBus::class.java).state
        waitFor("the saved queue") { queue.value.entries.map { it.songId } == listOf(1L, 2L) }
        assertFalse("a restored queue keeps the service", service.isStoppedBySelf)
    }

    @Test fun playEntersTheForegroundAndRestoresTheQueue() = entersTheForeground(WidgetActions.ACTION_PLAY_PAUSE)
    @Test fun nextEntersTheForegroundAndRestoresTheQueue() = entersTheForeground(WidgetActions.ACTION_NEXT)
    @Test fun previousEntersTheForegroundAndRestoresTheQueue() = entersTheForeground(WidgetActions.ACTION_PREVIOUS)

    @Test fun withNothingToResumeTheServiceStopsAndTheWidgetSaysSo() {
        WidgetStateStore.save(app, WidgetState(true, "One", "Artist", null, playing = false))
        tap(WidgetActions.ACTION_PLAY_PAUSE)
        waitFor("the service to stop") { service.isStoppedBySelf }
        assertTrue(service.isForegroundStopped)
        assertTrue("the notification must not stay behind", service.notificationShouldRemoved)
        assertEquals(WidgetState.EMPTY, WidgetStateStore.load(app))
    }

    /** The process was killed while playing: the stored state still says "playing". */
    @Test fun aNewServiceNeverShowsThePauseIconOfAnEarlierProcess() {
        WidgetStateStore.save(app, WidgetState(true, "One", "Artist", null, playing = true))
        controller = Robolectric.buildService(SonoraPlaybackService::class.java).create()
        assertFalse(WidgetStateStore.load(app).playing)
        assertTrue("the song itself stays", WidgetStateStore.load(app).hasTrack)
    }
}

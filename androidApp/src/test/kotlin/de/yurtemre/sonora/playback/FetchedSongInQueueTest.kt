package de.yurtemre.sonora.playback

import android.app.Application
import android.os.Looper
import androidx.media3.session.MediaSessionService
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.jam.JamFetchedSongs
import de.yurtemre.sonora.shared.model.QueueState
import de.yurtemre.sonora.shared.queue.load
import de.yurtemre.sonora.testing.FakeLibrary
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.koin.java.KoinJavaComponent.get
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The app's queue shows a song fetched from the Jam host, although the library doesn't have it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FetchedSongInQueueTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before fun setUp() {
        startTestKoin(app)
        shadowOf(app).declareActionUnbindable(MediaSessionService.SERVICE_INTERFACE) // no player needed for the queue list
    }
    @After fun tearDown() = stopKoin()

    @Test fun showsLibraryAndFetchedSongs() {
        val fetched = JamFetchedSongs()
        val bus = QueueStateBus()
        val playback = PlaybackConnectionImpl(
            app, FakeLibrary(listOf(testSong(1, "Mine"))),
            get(de.yurtemre.sonora.shared.settings.SettingsRepository::class.java), bus, fetched, SongEffectsBus(),
        )
        val song = fetched.add { testSong(it, "Fetched") }
        bus.state.value = QueueState().load(listOf(1L, song.id), song.id)
        val end = System.currentTimeMillis() + 5_000
        while (playback.queue.value.items.size < 2 && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertEquals(listOf("Mine", "Fetched"), playback.queue.value.items.map { it.song.title })
        assertEquals("Fetched", playback.player.value.currentSong?.title)
    }
}

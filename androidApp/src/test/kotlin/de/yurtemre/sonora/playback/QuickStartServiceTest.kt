package de.yurtemre.sonora.playback

import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.jam.JamPlaybackGuard
import de.yurtemre.sonora.jam.JamSyncState
import de.yurtemre.sonora.jam.JamUiState
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.FavoritesRepository
import de.yurtemre.sonora.shared.settings.PlaybackStateStore
import de.yurtemre.sonora.shared.settings.SavedPlaybackState
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.screens.jam.FakeJamControls
import de.yurtemre.sonora.widget.QuickStart
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
import org.robolectric.shadows.ShadowToast

/** A tap on the Quick start and Jump back in widgets while the app is not running. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class QuickStartServiceTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val jam = FakeJamControls()
    private val songs = listOf(
        testSong(1, "One").copy(album = "Blue", artist = "Ann", trackNumber = 2),
        testSong(2, "Two").copy(album = "Blue", artist = "Ann", trackNumber = 1),
        testSong(3, "Three").copy(album = "Red", artist = "Ben", trackNumber = 1),
    )
    private lateinit var controller: ServiceController<SonoraPlaybackService>
    private val service get() = shadowOf(controller.get())
    private val queue get() = get<QueueStateBus>(QueueStateBus::class.java).state.value

    @After fun tearDown() {
        runCatching { controller.destroy() }
        stopKoin()
    }

    private fun start(songs: List<Song> = this.songs) {
        startTestKoin(app, songs)
        loadKoinModules(module { single { QueueStateBus() }; single { DecoderInfoBus() }; single { JamPlaybackGuard(jam) } })
    }

    private fun tap(start: QuickStart, album: String? = null, artist: String? = null) {
        controller = Robolectric.buildService(SonoraPlaybackService::class.java).create()
        val intent = Intent(start.action).putExtra(QuickStart.EXTRA_ALBUM, album).putExtra(QuickStart.EXTRA_ALBUM_ARTIST, artist)
        controller.get().onStartCommand(intent, 0, 1)
        // With nothing to play the service may already have left the foreground again.
        assertTrue("never entered the foreground", service.lastForegroundNotification != null || service.isForegroundStopped)
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            assertTrue("timed out: $what", System.currentTimeMillis() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    private fun queued() = queue.entries.map { it.songId }

    @Test fun shuffleAllPlaysTheWholeLibraryShuffled() {
        start()
        tap(QuickStart.ShuffleAll)
        waitFor("the queue") { queued().size == 3 }
        assertEquals(setOf(1L, 2L, 3L), queued().toSet())
        assertTrue(queue.isShuffled)
        assertFalse(service.isStoppedBySelf)
    }

    @Test fun favoritesPlaysOnlyFavorites() {
        start()
        runBlocking { get<FavoritesRepository>(FavoritesRepository::class.java).setSongsFavorite(mapOf(1L to "/1", 3L to "/3"), true) }
        tap(QuickStart.Favorites)
        waitFor("the queue") { queued().isNotEmpty() }
        assertEquals(setOf(1L, 3L), queued().toSet())
    }

    @Test fun weeklyMixPlaysInItsOrder() {
        start()
        tap(QuickStart.WeeklyMix)
        waitFor("the queue") { queued().isNotEmpty() }
        assertFalse(queue.isShuffled)
    }

    @Test fun anAlbumPlaysInTrackOrder() {
        start()
        tap(QuickStart.Album, "Blue", "Ann")
        waitFor("the queue") { queued() == listOf(2L, 1L) }
        assertFalse(queue.isShuffled)
    }

    /** The tap's songs win over the queue of the last session, whichever is ready first. */
    @Test fun replacesTheSavedQueue() {
        start()
        runBlocking {
            get<PlaybackStateStore>(PlaybackStateStore::class.java).save(SavedPlaybackState(3, listOf(3), listOf(3), 0, isShuffled = false))
        }
        tap(QuickStart.Album, "Blue", "Ann")
        waitFor("the queue") { queued() == listOf(2L, 1L) }
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        assertEquals(listOf(2L, 1L), queued())
    }

    @Test fun withoutFavoritesItSaysSoAndStops() {
        start()
        tap(QuickStart.Favorites)
        waitFor("the service to stop") { service.isStoppedBySelf }
        assertEquals(app.getString(R.string.widget_start_no_favorites), ShadowToast.getTextOfLatestToast())
        assertTrue(service.notificationShouldRemoved)
    }

    @Test fun withoutFavoritesASavedQueueStays() {
        start()
        runBlocking {
            get<PlaybackStateStore>(PlaybackStateStore::class.java).save(SavedPlaybackState(3, listOf(3), listOf(3), 0, isShuffled = false))
        }
        tap(QuickStart.Favorites)
        waitFor("the toast") { ShadowToast.getTextOfLatestToast() != null }
        waitFor("the saved queue") { queued() == listOf(3L) }
        assertFalse(service.isStoppedBySelf)
    }

    @Test fun aJamGuestIsAskedInTheAppFirst() {
        start()
        jam.state.value = JamUiState.Joined("Host", emptyList(), 0, true, false, false, JamSyncState.InSync)
        tap(QuickStart.ShuffleAll)
        val guard = get<JamPlaybackGuard>(JamPlaybackGuard::class.java)
        waitFor("the question") { guard.pending.value != null }
        assertEquals(emptyList<Long>(), queued())
        waitFor("the toast") { ShadowToast.getTextOfLatestToast() == app.getString(R.string.widget_start_in_jam) }
    }
}

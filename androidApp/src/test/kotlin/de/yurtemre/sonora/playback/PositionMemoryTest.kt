package de.yurtemre.sonora.playback

import android.app.Application
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.library.PodcastRule
import de.yurtemre.sonora.shared.settings.InMemoryQueueBlobStore
import de.yurtemre.sonora.shared.settings.RememberedPositionStore
import de.yurtemre.sonora.testing.testSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** PLAY-30: the position belongs to podcasts, so a long file that was moved to the library starts at its beginning. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PositionMemoryTest {
    private val minute = 60_000L
    private val exo = PlayerFactory.create(ApplicationProvider.getApplicationContext<Application>(), chain = AudioChain())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = RememberedPositionStore(InMemoryQueueBlobStore(), scope)
    private val songs = listOf(
        testSong(1, "Episode").copy(durationMs = 60 * minute),
        testSong(2, "Long mix").copy(durationMs = 60 * minute),
        testSong(3, "Short episode").copy(durationMs = 6 * minute),
    ).associateBy { it.id.toString() }
    private val rule = PodcastRule(mapOf(songs.getValue("2").filePath to false, songs.getValue("3").filePath to true), minutes = 20)

    @After fun tearDown() { exo.release(); scope.cancel() }

    @Test fun onlyPodcastsGoOnWhereTheyWereLeft() {
        songs.values.forEach { store.remember(it.filePath, 5 * minute) }
        PositionMemory(exo, store, scope, songOf = { songs[it.mediaId] }, isPodcast = rule::isPodcast, active = { true })
        fun startOf(id: String): Long {
            exo.setMediaItem(MediaItem.Builder().setMediaId(id).setUri("file:///music/$id.mp3").build())
            shadowOf(Looper.getMainLooper()).idle()
            return exo.currentPosition
        }
        assertEquals(listOf(5 * minute, 0L, 5 * minute), listOf("1", "2", "3").map(::startOf))
    }
}

package de.yurtemre.sonora.playback

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.model.QueueState
import de.yurtemre.sonora.shared.queue.currentEntry
import de.yurtemre.sonora.shared.queue.load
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
import java.time.Duration

/** D-136: a scan gave the songs of a loaded queue other ids. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RenumberedQueueTest {
    private val exo = PlayerFactory.create(ApplicationProvider.getApplicationContext<Application>(), chain = AudioChain())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queue = QueueController(
        SonoraForwardingPlayer(exo, scope), scope, songs = { ids -> ids.associateWith { testSong(it, "s$it") } },
    )
    private val shifted = mapOf(1L to 2L, 2L to 3L, 3L to 1L)

    @After fun tearDown() { exo.release(); scope.cancel() }

    private fun runUntil(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < end && !done()) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
    }

    @Test fun theQueueKeepsItsSongsAndThePlayerIsLeftAlone() {
        queue.setQueue(QueueState().load(listOf(1L, 2L, 3L), 2L), playWhenReady = false)
        runUntil { exo.mediaItemCount == 3 }
        val playing = exo.currentMediaItem
        queue.onSongIdsChanged(shifted)
        assertEquals(listOf(2L, 3L, 1L), queue.state.value.entries.map { it.songId })
        assertEquals(listOf(2L, 3L, 1L), queue.state.value.original.map { it.songId })
        assertEquals(3L, queue.state.value.currentEntry?.songId)
        assertEquals("s2", queue.cachedSong(3)?.title)
        assertEquals(3L, queue.cachedSong(3)?.id)
        assertEquals(playing, exo.currentMediaItem)
    }

    @Test fun aQueueThatIsStillLoadingFollowsToo() {
        queue.setQueue(QueueState().load(listOf(1L, 2L, 3L), 2L), playWhenReady = false)
        queue.onSongIdsChanged(shifted)
        assertEquals(listOf(2L, 3L, 1L), queue.latestState.entries.map { it.songId })
        runUntil { exo.mediaItemCount == 3 }
        assertEquals(listOf(2L, 3L, 1L), queue.state.value.entries.map { it.songId })
    }
}

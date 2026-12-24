package de.yurtemre.sonora.playback

import android.app.Application
import android.os.Looper
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.model.QueueState
import de.yurtemre.sonora.shared.model.RepeatMode
import de.yurtemre.sonora.shared.queue.currentEntry
import de.yurtemre.sonora.shared.queue.load
import de.yurtemre.sonora.testing.testSong
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** B-3: repeat-all put a whole library into the player, and every change of the queue went through all of it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LongRepeatAllQueueTest {
    private val exo = PlayerFactory.create(ApplicationProvider.getApplicationContext<Application>(), chain = AudioChain())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val player = SonoraForwardingPlayer(exo, scope)
    private val queue = QueueController(player, scope, songs = { ids -> ids.associateWith { testSong(it, "s$it") } })

    @After fun tearDown() { exo.release(); scope.cancel() }

    private fun runUntil(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end && !done()) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
    }

    private fun load(songs: Int, startAt: Long) {
        queue.setQueue(QueueState(repeat = RepeatMode.All).load((1L..songs).toList(), startAt), playWhenReady = false)
        runUntil { exo.mediaItemCount > 0 }
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
    }

    @Test fun aHugeQueueStaysAWindowAndStillGoesRound() {
        load(songs = 5_000, startAt = 5_000)
        assertTrue("${exo.mediaItemCount} songs in the player", exo.mediaItemCount < 100)
        // With part of the queue in it, ExoPlayer would go round that part.
        assertEquals(Player.REPEAT_MODE_OFF, exo.repeatMode)
        assertEquals("what a car shows", Player.REPEAT_MODE_ALL, player.repeatMode)
        queue.onEnded()
        runUntil { queue.state.value.currentEntry?.songId == 1L }
        assertEquals(1L, queue.state.value.currentEntry?.songId)
        queue.applyEdit(queue.state.value.copy(playlistContext = "p"))
        runUntil { queue.state.value.playlistContext == "p" }
        assertTrue("${exo.mediaItemCount} songs in the player", exo.mediaItemCount < 100)
    }

    @Test fun anOrdinaryQueueIsLoadedWholeForAGaplessRound() {
        load(songs = 200, startAt = 100)
        runUntil { exo.mediaItemCount == 200 }
        assertEquals(200, exo.mediaItemCount)
        assertEquals(Player.REPEAT_MODE_ALL, exo.repeatMode)
    }
}

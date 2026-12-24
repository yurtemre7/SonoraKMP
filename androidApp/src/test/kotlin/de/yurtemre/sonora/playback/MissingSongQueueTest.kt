package de.yurtemre.sonora.playback

import android.app.Application
import android.os.Looper
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.model.QueueState
import de.yurtemre.sonora.shared.queue.load
import de.yurtemre.sonora.testing.testSong
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** A queue can hold a song that is no longer in the library (file deleted, SD card out). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MissingSongQueueTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    /** Loads the queue and runs the player until [done] (the player's clock only moves when the test moves it). */
    private fun load(currentId: Long, done: (Player) -> Boolean, check: (Player, Throwable?) -> Unit) {
        val exo = PlayerFactory.create(app, chain = AudioChain())
        var crash: Throwable? = null
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, t -> crash = t })
        val queue = QueueController(
            SonoraForwardingPlayer(exo, scope), scope,
            songs = { ids -> ids.filter { it != 3L }.associateWith { testSong(it, "s$it") } },
        )
        queue.setQueue(QueueState().load(listOf(1L, 2L, 3L, 4L), currentId))
        val end = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < end && crash == null && !done(exo)) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
        try {
            check(exo, crash)
        } finally {
            exo.release()
            scope.cancel()
        }
    }

    @Test fun itKeepsItsPlaceInTheQueueWithoutCrashing() = load(currentId = 1L, done = { it.mediaItemCount == 4 }) { player, crash ->
        assertNull("crashed: ${crash?.stackTraceToString()?.take(500)}", crash)
        assertEquals("every entry keeps its position", 4, player.mediaItemCount)
    }

    /** The service skips errors of this range (see `handlePlayerError`) and goes on with the next song. */
    @Test fun reachingItIsAnErrorTheServiceSkips() = load(currentId = 3L, done = { it.playerError != null }) { player, crash ->
        assertNull("crashed: ${crash?.stackTraceToString()?.take(500)}", crash)
        assertNotNull(player.playerError)
        assertEquals(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, player.playerError!!.errorCode)
        assertTrue(player.playerError!!.errorCode in 2000..4999)
    }
}

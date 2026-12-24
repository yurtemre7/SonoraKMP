package de.yurtemre.sonora.playback

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.model.QueueState
import de.yurtemre.sonora.shared.model.ReplayGainInfo
import de.yurtemre.sonora.shared.model.ReplayGainMode
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.queue.currentEntry
import de.yurtemre.sonora.shared.queue.load
import de.yurtemre.sonora.testing.testSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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
    private val library = HashMap<Long, Song>()
    private val exo = PlayerFactory.create(ApplicationProvider.getApplicationContext<Application>(), chain = AudioChain())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queue = QueueController(
        SonoraForwardingPlayer(exo, scope), scope, songs = { ids -> ids.associateWith { library[it] ?: testSong(it, "s$it") } },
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

    private fun changeLibrary(vararg songs: Song) {
        songs.forEach { library[it.id] = it }
        scope.launch { queue.onLibraryChanged((1L..3L).associateWith { library[it] ?: testSong(it, "s$it") }) }
    }

    @Test fun aNewLoudnessIsHeardInTheSongThatPlays() {
        queue.gains = GainSchedule()
        queue.replayGainMode = ReplayGainMode.Track
        queue.setQueue(QueueState().load(listOf(1L, 2L, 3L), 1L), playWhenReady = false)
        runUntil { exo.mediaItemCount == 3 }
        val quieter = ReplayGainInfo(trackGain = -6.0)
        changeLibrary(testSong(1, "s1").copy(replayGain = quieter), testSong(3, "s3").copy(replayGain = quieter))
        runUntil { queue.gainFor(exo.getMediaItemAt(2)).linear < 1f }
        assertEquals(0.501f, queue.gains!!.processor.gain, 0.001f)
        assertEquals(listOf(0.501f, 1f, 0.501f), List(3) { queue.gainFor(exo.getMediaItemAt(it)).linear }.map { Math.round(it * 1000) / 1000f })
    }

    /** The new list can arrive before the news that ids changed: song 1 must not become the song that has its id now. */
    @Test fun anIdThatWentToAnotherSongIsNotTakenForAnEdit() {
        queue.setQueue(QueueState().load(listOf(1L), 1L), playWhenReady = false)
        runUntil { exo.mediaItemCount == 1 }
        changeLibrary(testSong(1, "s3").copy(filePath = "/music/3.mp3"), testSong(2, "s1").copy(filePath = "/music/1.mp3"))
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)); Thread.sleep(5) }
        assertEquals("s1", exo.currentMediaItem?.mediaMetadata?.title)
        queue.onSongIdsChanged(shifted)
        assertEquals("s1", queue.cachedSong(2)?.title)
    }
}

package de.yurtemre.sonora.jam

import de.yurtemre.sonora.playback.api.QueueItemUi
import de.yurtemre.sonora.playback.api.QueueUiState
import de.yurtemre.sonora.shared.jam.JamSettings
import de.yurtemre.sonora.shared.jam.JamStateFrame
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** A Jam runs on the main thread, and a queue or library can hold thousands of songs: how often they are walked, and where. */
@OptIn(ExperimentalCoroutinesApi::class)
class JamWorkTest : JamControllerTestBase() {
    private class CountedList<T>(private val items: List<T>) : List<T> by items {
        var walks = 0
        override fun iterator(): Iterator<T> { walks++; return items.iterator() }
    }

    @Test fun theHostMapsItsQueueOnceHoweverOftenThePlayerReports() = runTest {
        val jam = controller()
        val items = CountedList(listOf(a, b, c).mapIndexed { i, s -> QueueItemUi(i.toLong(), s) })
        playback.queue.value = QueueUiState(items, 0)
        jam.host(JamSettings())
        advanceTimeBy(1_000)
        repeat(5) {
            playback.player.value = playback.player.value.copy(isPlaying = it % 2 == 0)
            advanceTimeBy(1_000)
        }
        assertEquals(1, items.walks)

        playback.queue.value = QueueUiState(listOf(QueueItemUi(7, c), QueueItemUi(8, a)), 1)
        advanceTimeBy(1_000)
        val sent = transport.broadcasts.filterIsInstance<JamStateFrame>().last().state
        assertEquals(listOf(c.jam(), a.jam()), sent.queue)
        assertEquals(1, sent.index)
    }
}

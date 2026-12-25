package de.yurtemre.sonora.jam

import de.yurtemre.sonora.playback.api.QueueItemUi
import de.yurtemre.sonora.playback.api.QueueUiState
import de.yurtemre.sonora.shared.jam.CommonGround
import de.yurtemre.sonora.shared.jam.JamCommonHashes
import de.yurtemre.sonora.shared.jam.JamEvent
import de.yurtemre.sonora.shared.jam.JamSettings
import de.yurtemre.sonora.shared.jam.JamStateFrame
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Jam runs on the main thread, and a queue or library can hold thousands of songs: how often they are walked, and where. */
@OptIn(ExperimentalCoroutinesApi::class)
class JamWorkTest : JamControllerTestBase() {
    private class CountedList<T>(private val items: List<T>) : List<T> by items {
        var walks = 0
        override fun iterator(): Iterator<T> { walks++; return items.iterator() }
    }

    /** Keeps what the Jam hands to its compute dispatcher until the test runs it. */
    private class HeldDispatcher : CoroutineDispatcher() {
        private val held = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { held += block }
        fun runAll() { while (held.isNotEmpty()) held.removeFirst().run() }
    }

    private val held = HeldDispatcher()

    private fun lastSalt() = transport.broadcasts.filterIsInstance<JamStateFrame>().last().state.commonSalt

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

    @Test fun aGuestsAddsReadTheHostsLibraryOnce() = runTest {
        val library = CountedList(listOf(a, b, c))
        val jam = controller(library)
        jam.host(JamSettings())
        runCurrent()
        transport.eventChannel.trySend(JamEvent.GuestJoined("g1", "Ann"))
        repeat(5) { transport.eventChannel.trySend(JamEvent.AddRequest("g1", b.jam())) }
        runCurrent()
        assertEquals(5, playback.calls.count { it == "addToQueue:2" })
        assertEquals(1, library.walks)
    }

    @Test fun theHostHashesItsLibraryOffTheJamsThreadAndThenOffersIt() = runTest {
        compute = held
        val library = CountedList(listOf(a, b, c))
        val jam = controller(library)
        jam.host(JamSettings())
        advanceTimeBy(1_000)
        jam.setCommonGround(true)
        advanceTimeBy(1_000)
        assertEquals(0, library.walks)
        assertNull(lastSalt()) // no guest may send a list before there is something to compare it with
        assertTrue((jam.state.value as JamUiState.Hosting).commonGround.enabled) // the switch answers at once

        held.runAll()
        runCurrent()
        assertEquals(1, library.walks)
        assertNotNull(lastSalt())
    }

    @Test fun aHostThatChangesItsMindWhileHashingOffersNothing() = runTest {
        compute = held
        val jam = controller()
        jam.host(JamSettings())
        jam.setCommonGround(true)
        runCurrent()
        jam.setCommonGround(false)
        held.runAll()
        advanceTimeBy(1_000)
        assertTrue(transport.broadcasts.filterIsInstance<JamStateFrame>().all { it.state.commonSalt == null })
        assertFalse((jam.state.value as JamUiState.Hosting).commonGround.enabled)

        jam.setCommonGround(true)
        jam.endJam()
        val before = transport.broadcasts.size
        held.runAll()
        runCurrent()
        assertEquals(before, transport.broadcasts.size)
    }

    @Test fun theGuestHashesItsLibraryOffTheJamsThreadOncePerSalt() = runTest {
        compute = held
        val library = CountedList(listOf(a, b, c))
        val jam = controller(library)
        val link = joined(jam)
        link.deliver(JamStateFrame(state().copy(commonSalt = "salt")))
        jam.setCommonGround(true)
        runCurrent()
        link.deliver(JamStateFrame(state().copy(commonSalt = "salt"))) // a keep-alive meanwhile does not start it again
        runCurrent()
        assertEquals(0, library.walks)
        assertTrue(link.lists().isEmpty())

        held.runAll()
        runCurrent()
        assertEquals(1, library.walks)
        assertEquals(3, link.lists().single().hashes.size)
    }

    @Test fun aGuestThatOptsOutWhileHashingNeverSendsItsList() = runTest {
        compute = held
        val jam = controller()
        val link = joined(jam)
        link.deliver(JamStateFrame(state().copy(commonSalt = "salt")))
        jam.setCommonGround(true)
        runCurrent()
        jam.setCommonGround(false)
        held.runAll()
        runCurrent()
        assertTrue(link.lists().isEmpty())
    }

    @Test fun aListForAnOldSaltIsDropped() = runTest {
        compute = held
        val jam = controller()
        val link = joined(jam)
        jam.setCommonGround(true)
        link.deliver(JamStateFrame(state().copy(commonSalt = "old")))
        runCurrent()
        link.deliver(JamStateFrame(state())) // withdrawn
        runCurrent()
        held.runAll()
        runCurrent()
        assertTrue(link.lists().isEmpty())

        link.deliver(JamStateFrame(state().copy(commonSalt = "old")))
        runCurrent()
        link.deliver(JamStateFrame(state().copy(commonSalt = "new")))
        runCurrent()
        held.runAll()
        runCurrent()
        assertTrue(CommonGround.hash("new", a.title, a.artist) in link.lists().single().hashes)
    }

    @Test fun aListThatWasBeingHashedWhenTheConnectionBrokeGoesOutOnceOnTheNewOne() = runTest {
        compute = held
        val jam = controller()
        val link = joined(jam)
        jam.setCommonGround(true)
        link.deliver(JamStateFrame(state().copy(commonSalt = "salt")))
        runCurrent()
        val next = FakeLink(offsetMs = 0)
        connector.reconnects.addLast(next)
        link.drop()
        runCurrent()
        held.runAll()
        runCurrent()
        assertTrue((link.lists() + next.lists()).isEmpty()) // the host's next state asks for it
        next.deliver(JamStateFrame(state().copy(commonSalt = "salt")))
        runCurrent()
        held.runAll()
        runCurrent()
        assertEquals(3, next.lists().single().hashes.size)
    }

    private fun FakeLink.lists() = sent.filterIsInstance<JamCommonHashes>()
}

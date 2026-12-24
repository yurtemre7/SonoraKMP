package de.yurtemre.sonora.jam

import de.yurtemre.sonora.shared.jam.FETCH_CHUNK_BYTES
import de.yurtemre.sonora.shared.jam.JamEvent
import de.yurtemre.sonora.shared.jam.JamFetchChunk
import de.yurtemre.sonora.shared.jam.JamFetchError
import de.yurtemre.sonora.shared.jam.JamFetchRequest
import de.yurtemre.sonora.shared.jam.JamSettings
import de.yurtemre.sonora.shared.jam.JamSong
import de.yurtemre.sonora.shared.jam.JamStateFrame
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Songs the host sends to a guest that lacks them. */
@OptIn(ExperimentalCoroutinesApi::class)
class JamFetchTest : JamControllerTestBase() {
    private val ana = "ana"

    // ---- host ------------------------------------------------------------------------------------------------------

    private suspend fun TestScope.hosting(): JamController {
        val jam = controller()
        jam.host(JamSettings(allowGuestFetch = true))
        playback.hostQueue(listOf(a, b, c), index = 0, playing = false)
        transport.eventChannel.send(JamEvent.GuestJoined(ana, "Ana"))
        runCurrent()
        transport.sent.clear()
        return jam
    }

    private suspend fun TestScope.ask(vararg songs: JamSong) {
        songs.forEach { transport.eventChannel.send(JamEvent.FetchRequest(ana, it)) }
        runCurrent()
    }

    private val chunks get() = transport.sent.map { it.second }.filterIsInstance<JamFetchChunk>()

    @Test fun aSecondSongWaitsForTheFirst() = runTest {
        hosting()
        songSizes[1] = 2L * FETCH_CHUNK_BYTES + 5
        transport.bulkGate = Channel(Channel.UNLIMITED)
        ask(a.jam(), b.jam())
        repeat(4) { transport.bulkGate!!.send(Unit) }
        runCurrent()
        assertEquals(listOf("A" to 0, "A" to 1, "A" to 2, "B" to 0), chunks.map { it.song.title to it.chunkIndex })
        assertEquals(listOf(3, 3, 3, 1), chunks.map { it.totalChunks })
        assertEquals("both files are closed again", listOf(1L, 2L), closedSongs)
    }

    @Test fun onlyOnePieceIsReadAheadOfTheNetwork() = runTest {
        hosting()
        songSizes[1] = 20L * FETCH_CHUNK_BYTES
        transport.bulkGate = Channel(Channel.UNLIMITED)
        ask(a.jam())
        assertEquals(0, chunks.size)
        transport.bulkGate!!.send(Unit)
        runCurrent()
        assertEquals(1, chunks.size)
    }

    @Test fun turningItOffTellsTheGuestWhatWillNotCome() = runTest {
        val jam = hosting()
        transport.bulkGate = Channel()
        ask(a.jam(), b.jam())
        jam.setAllowGuestFetch(false)
        runCurrent()
        val errors = transport.sent.map { it.second }.filterIsInstance<JamFetchError>()
        assertEquals(listOf("A", "B"), errors.map { it.song.title })
        assertTrue(chunks.isEmpty())
    }

    // ---- guest -----------------------------------------------------------------------------------------------------

    private fun JamController.fetchState(): JamFetchState =
        (state.value as JamUiState.Joined).queue.single { it.song == missing.jam() }.fetchState

    private fun TestScope.offered(allowed: Boolean = true) =
        JamStateFrame(state(a, missing).copy(allowGuestFetch = allowed))

    private fun chunk(index: Int, total: Int, data: String = "AAAA", song: JamSong = missing.jam()) =
        JamFetchChunk(song, index, total, "mp3", data)

    @Test fun piecesGoStraightIntoOneFile() = runTest {
        val jam = controller()
        val link = joined(jam)
        link.deliver(offered())
        runCurrent()
        assertTrue(jam.requestFetch(missing.jam()))
        link.deliver(chunk(0, 2, "Zmly"))
        runCurrent()
        assertEquals(listOf("/cache/0.mp3" to "Zmly"), written)
        assertEquals(JamFetchState.Fetching, jam.fetchState())
        link.deliver(chunk(1, 2, "c3Q="))
        runCurrent()
        assertEquals(listOf("/cache/0.mp3" to "Zmly", "/cache/0.mp3" to "c3Q="), written)
        assertEquals(JamFetchState.Fetched, jam.fetchState())
    }

    @Test fun aSongNobodyAskedForIsIgnored() = runTest {
        val jam = controller()
        val link = joined(jam)
        link.deliver(offered())
        link.deliver(chunk(0, 1))
        runCurrent()
        assertTrue(written.isEmpty())
        assertEquals(JamFetchState.None, jam.fetchState())
    }

    @Test fun aPieceOutOfTurnFailsTheSong() = runTest {
        val jam = controller()
        val link = joined(jam)
        link.deliver(offered())
        runCurrent()
        jam.requestFetch(missing.jam())
        link.deliver(chunk(1, 2))
        runCurrent()
        assertEquals(JamFetchState.Failed, jam.fetchState())
        assertTrue("it can be tried again", jam.requestFetch(missing.jam()))
    }

    @Test fun aDropDuringAFetchLetsTheGuestAskAgain() = runTest {
        val jam = controller()
        val link = joined(jam)
        link.deliver(offered())
        runCurrent()
        assertTrue(jam.requestFetch(missing.jam()))
        link.deliver(chunk(0, 2))
        runCurrent()

        val again = FakeLink(offsetMs = 0)
        connector.reconnects.addLast(again)
        link.drop()
        runCurrent()
        again.deliver(offered())
        runCurrent()
        assertEquals(JamFetchState.None, jam.fetchState())
        assertTrue(jam.requestFetch(missing.jam()))
        assertEquals(1, again.sent.filterIsInstance<JamFetchRequest>().size)
        again.deliver(chunk(0, 1))
        runCurrent()
        assertEquals(JamFetchState.Fetched, jam.fetchState())
    }

    @Test fun nothingIsLeftWaitingWhenTheHostTurnsItOff() = runTest {
        val jam = controller()
        val link = joined(jam)
        link.deliver(offered())
        runCurrent()
        jam.requestFetch(missing.jam())
        link.deliver(offered(allowed = false))
        runCurrent()
        assertEquals(JamFetchState.None, jam.fetchState())
        assertFalse(jam.requestFetch(missing.jam()))
    }
}

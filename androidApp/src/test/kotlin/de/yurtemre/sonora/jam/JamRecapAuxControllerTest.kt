package de.yurtemre.sonora.jam

import de.yurtemre.sonora.shared.jam.JamAction
import de.yurtemre.sonora.shared.jam.JamEnd
import de.yurtemre.sonora.shared.jam.JamEvent
import de.yurtemre.sonora.shared.jam.JamRecapPerson
import de.yurtemre.sonora.shared.jam.JamServer
import de.yurtemre.sonora.shared.jam.JamSettings
import de.yurtemre.sonora.shared.jam.JamStateFrame
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Jam recap (who, how long, which songs; memory only) and "pass the aux" through the controller. */
@OptIn(ExperimentalCoroutinesApi::class)
class JamRecapAuxControllerTest : JamControllerTestBase() {
    private fun settle() = JamController.HOST_DEBOUNCE_MS + 1

    // ---- recap ------------------------------------------------------------------------------------------------------

    @Test fun hostRecapListsGuestsDurationAndSongsInOrder() = runTest {
        val jam = controller()
        jam.host(JamSettings())
        transport.eventChannel.trySend(JamEvent.GuestJoined("g1", "Ann"))
        transport.eventChannel.trySend(JamEvent.GuestJoined("g2", "Ben"))
        playback.hostQueue(listOf(a, b, c), index = 0, playing = true)
        advanceTimeBy(settle())
        playback.hostQueue(listOf(a, b, c), index = 1, playing = true)
        advanceTimeBy(settle())
        playback.hostQueue(listOf(a, b, c), index = 2, playing = true)
        advanceTimeBy(60_000)
        assertNull(jam.recap.value)

        jam.endJam()
        runCurrent()

        val recap = jam.recap.value!!
        assertEquals(listOf(a, b, c).map { it.jam() }, recap.songs)
        assertEquals(
            listOf(JamRecapPerson("Guest phone", isHost = true, isYou = true), JamRecapPerson("Ann", false, false), JamRecapPerson("Ben", false, false)),
            recap.people,
        )
        assertTrue(recap.durationMs >= 60_000)

        jam.dismissRecap()
        assertNull(jam.recap.value)
    }

    @Test fun aJamWithNothingInItLeavesNoRecap() = runTest {
        val jam = controller()
        jam.host(JamSettings())
        advanceTimeBy(1_000)
        jam.endJam()
        runCurrent()
        assertNull(jam.recap.value)
    }

    @Test fun aGuestSeesTheRecapWhenTheHostEndsTheJam() = runTest {
        val jam = controller()
        val link = joined(jam)
        link.deliver(JamStateFrame(state(a, b, index = 0)))
        advanceTimeBy(1_000)
        link.deliver(JamStateFrame(state(a, b, index = 1, hostTimeMs = testScheduler.currentTime)))
        advanceTimeBy(1_000)
        assertNull(jam.recap.value) // not yet over
        link.deliver(JamEnd(JamServer.REASON_HOST_ENDED))
        runCurrent()
        playback.finishSong()
        runCurrent()

        assertTrue(jam.state.value is JamUiState.Ended)
        val recap = jam.recap.value!!
        assertEquals(listOf(a.jam(), b.jam()), recap.songs)
        assertEquals(listOf("Host phone", "Guest phone"), recap.people.map { it.name })
        assertTrue(recap.people[0].isHost)
        assertTrue(recap.people[1].isYou)

        // Leaving afterwards does not replace it with a newer one.
        jam.dismiss()
        assertEquals(recap, jam.recap.value)
    }

    @Test fun aGuestLeavingGetsARecapToo() = runTest {
        val jam = controller()
        val link = joined(jam)
        link.deliver(JamStateFrame(state(a, b)))
        advanceTimeBy(1_000)
        jam.leave()
        assertEquals(listOf(a.jam()), jam.recap.value!!.songs)
    }

    @Test fun saveRecapMakesAPlaylistOfTheSongsThisPhoneHas() = runTest {
        val jam = controller(library = listOf(a, c))
        jam.host(JamSettings())
        playback.hostQueue(listOf(a, missing, c, a), index = 0, playing = true)
        advanceTimeBy(settle())
        for (i in 1..3) {
            playback.hostQueue(listOf(a, missing, c, a), index = i, playing = true)
            advanceTimeBy(settle())
        }
        jam.endJam()
        runCurrent()
        assertEquals(4, jam.recap.value!!.songCount)

        assertEquals(2, jam.saveRecapAsPlaylist("Jam night"))
        assertEquals(listOf("Jam night" to listOf(a.id, c.id)), playlists)
    }

    @Test fun savingWithNoSongsOnThisPhoneMakesNoPlaylist() = runTest {
        val jam = controller(library = listOf(c))
        jam.host(JamSettings())
        playback.hostQueue(listOf(a), index = 0, playing = true)
        advanceTimeBy(settle())
        jam.endJam()
        runCurrent()
        assertEquals(0, jam.saveRecapAsPlaylist("x"))
        assertTrue(playlists.isEmpty())
        jam.dismissRecap()
        assertEquals(0, jam.saveRecapAsPlaylist("y")) // nothing left to save
    }

    // ---- pass the aux -----------------------------------------------------------------------------------------------

    @Test fun passingTheAuxLetsThatGuestControlAndAddThenTakeBackRevokesIt() = runTest {
        val jam = controller(library = listOf(a, b, c))
        jam.host(JamSettings(guestsCanAdd = false, guestsCanControl = false))
        playback.hostQueue(listOf(a, b), index = 0, playing = true)
        transport.eventChannel.trySend(JamEvent.GuestJoined("g1", "Ann"))
        transport.eventChannel.trySend(JamEvent.GuestJoined("g2", "Ben"))
        runCurrent()

        jam.passAux("g1")
        runCurrent()
        assertEquals("g1", (jam.state.value as JamUiState.Hosting).auxGuestId)
        assertEquals("g1", transport.broadcasts.filterIsInstance<JamStateFrame>().last().state.auxGuestId)

        transport.eventChannel.trySend(JamEvent.Control("g1", JamAction.Next, 0))
        transport.eventChannel.trySend(JamEvent.AddRequest("g1", c.jam()))
        transport.eventChannel.trySend(JamEvent.Control("g2", JamAction.Pause, 0))
        transport.eventChannel.trySend(JamEvent.AddRequest("g2", c.jam()))
        runCurrent()
        assertEquals(listOf("skipToQueueItem:1"), playback.calls.filter { it.startsWith("skipTo") })
        assertEquals(listOf("addToQueue:3"), playback.calls.filter { it.startsWith("addToQueue") })
        assertEquals(0, playback.calls.count { it == "pause" })

        jam.takeAux()
        runCurrent()
        assertNull((jam.state.value as JamUiState.Hosting).auxGuestId)
        assertNull(transport.broadcasts.filterIsInstance<JamStateFrame>().last().state.auxGuestId)
        playback.calls.clear()
        transport.eventChannel.trySend(JamEvent.Control("g1", JamAction.Pause, 0))
        runCurrent()
        assertTrue(playback.calls.isEmpty())
    }

    @Test fun removingTheHolderTakesTheAuxBack() = runTest {
        val jam = controller()
        jam.host(JamSettings())
        transport.eventChannel.trySend(JamEvent.GuestJoined("g1", "Ann"))
        runCurrent()
        jam.passAux("g1")
        runCurrent()
        jam.kick("g1")
        runCurrent()
        assertEquals(listOf("g1"), transport.kicked)
        assertNull((jam.state.value as JamUiState.Hosting).auxGuestId)
        assertNull(transport.broadcasts.filterIsInstance<JamStateFrame>().last().state.auxGuestId)
    }

    @Test fun passingToAStrangerChangesNothing() = runTest {
        val jam = controller()
        jam.host(JamSettings())
        runCurrent()
        transport.broadcasts.clear()
        jam.passAux("ghost")
        runCurrent()
        assertNull((jam.state.value as JamUiState.Hosting).auxGuestId)
        assertTrue(transport.broadcasts.isEmpty())
    }

    @Test fun aGuestWithTheAuxGetsAddAndControlWhateverTheHostAllows() = runTest {
        val jam = controller()
        val link = joined(jam, FakeLink(offsetMs = 0).also { it.guestId = "me" })
        val without = state(a, b)
        link.deliver(JamStateFrame(without))
        advanceTimeBy(1_000)
        var joinedUi = jam.state.value as JamUiState.Joined
        assertFalse(joinedUi.hasAux)
        assertFalse(joinedUi.canControl)
        jam.requestNext()
        assertTrue(link.sent.isEmpty())

        link.deliver(JamStateFrame(without.copy(auxGuestId = "me", guestsCanAdd = false)))
        advanceTimeBy(1_000)
        joinedUi = jam.state.value as JamUiState.Joined
        assertTrue(joinedUi.hasAux)
        assertTrue(joinedUi.canControl)
        assertTrue(joinedUi.canAdd)
        jam.requestPlay()
        assertEquals(1, link.sent.size)
        assertEquals(1, jam.requestAdd(listOf(c)))

        // Someone else holds it: back to the host's settings.
        link.deliver(JamStateFrame(without.copy(auxGuestId = "other", guestsCanAdd = false)))
        advanceTimeBy(1_000)
        joinedUi = jam.state.value as JamUiState.Joined
        assertFalse(joinedUi.hasAux)
        assertFalse(joinedUi.canControl)
        assertFalse(joinedUi.canAdd)
        assertEquals(0, jam.requestAdd(listOf(c)))
    }
}

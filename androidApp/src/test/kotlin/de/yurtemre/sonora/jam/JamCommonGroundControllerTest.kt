package de.yurtemre.sonora.jam

import de.yurtemre.sonora.shared.jam.CommonGround
import de.yurtemre.sonora.shared.jam.JamCommonHashes
import de.yurtemre.sonora.shared.jam.JamCommonResult
import de.yurtemre.sonora.shared.jam.JamEvent
import de.yurtemre.sonora.shared.jam.JamSettings
import de.yurtemre.sonora.shared.jam.JamStateFrame
import de.yurtemre.sonora.shared.model.Song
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

/** Common ground (D-96) through the Jam controller: opt-in only, per Jam, salted hashes in, the shared songs out. */
@OptIn(ExperimentalCoroutinesApi::class)
class JamCommonGroundControllerTest : JamControllerTestBase() {
    private fun hash(salt: String, s: Song) = CommonGround.hash(salt, s.title, s.artist)

    private fun hostState(jam: JamController) = jam.state.value as JamUiState.Hosting
    private fun joinedState(jam: JamController) = jam.state.value as JamUiState.Joined

    @Test fun hostOffersNothingUntilItOptsIn() = runTest {
        val jam = controller()
        jam.host(JamSettings())
        advanceTimeBy(1_000)
        assertFalse(hostState(jam).commonGround.enabled)
        assertTrue(transport.broadcasts.filterIsInstance<JamStateFrame>().all { it.state.commonSalt == null })

        // An unsolicited list is ignored while nothing is offered.
        transport.eventChannel.trySend(JamEvent.GuestJoined("g1", "Ann"))
        transport.eventChannel.trySend(JamEvent.CommonHashes("g1", listOf(hash("x", a))))
        runCurrent()
        assertTrue(transport.sent.none { it.second is JamCommonResult })
    }

    @Test fun hostIntersectsAGuestsHashesAndSendsBackOnlyTheCommonOnes() = runTest {
        val jam = controller(listOf(a, b, c))
        jam.host(JamSettings())
        advanceTimeBy(1_000)
        jam.setCommonGround(true)
        runCurrent()
        val salt = transport.broadcasts.filterIsInstance<JamStateFrame>().last().state.commonSalt
        assertNotNull(salt)
        assertTrue(hostState(jam).commonGround.enabled)
        assertFalse(hostState(jam).commonGround.ready) // nobody to compare with yet

        transport.eventChannel.trySend(JamEvent.GuestJoined("g1", "Ann"))
        // The guest has A and B (and a song the host lacks).
        transport.eventChannel.trySend(JamEvent.CommonHashes("g1", listOf(hash(salt!!, a), hash(salt, b), hash(salt, missing))))
        runCurrent()

        val result = transport.sent.map { it.second }.filterIsInstance<JamCommonResult>().last()
        assertEquals(2, result.participants)
        assertEquals(setOf(hash(salt, a), hash(salt, b)), result.hashes.toSet())
        val ui = hostState(jam).commonGround
        assertTrue(ui.ready)
        assertEquals(listOf(a, b), ui.songs)

        assertEquals(2, jam.queueCommonGround())
        assertTrue("addToQueue:1, 2" in playback.calls)

        // The guest opts out again: nothing is compared any more.
        transport.eventChannel.trySend(JamEvent.CommonHashes("g1", emptyList()))
        runCurrent()
        assertTrue(hostState(jam).commonGround.songs.isEmpty())
    }

    @Test fun stoppingTheOfferWithdrawsTheSaltAndEveryNewOfferUsesANewSalt() = runTest {
        val jam = controller()
        jam.host(JamSettings())
        jam.setCommonGround(true)
        advanceTimeBy(1_000)
        val first = transport.broadcasts.filterIsInstance<JamStateFrame>().last().state.commonSalt
        jam.setCommonGround(false)
        advanceTimeBy(1_000)
        assertNull(transport.broadcasts.filterIsInstance<JamStateFrame>().last().state.commonSalt)
        jam.setCommonGround(true)
        advanceTimeBy(1_000)
        val second = transport.broadcasts.filterIsInstance<JamStateFrame>().last().state.commonSalt
        assertNotNull(first)
        assertNotNull(second)
        assertTrue(first != second)
    }

    @Test fun guestSendsNothingUntilItOptsInAndThenOnlyHashes() = runTest {
        val jam = controller(listOf(a, b))
        val link = joined(jam)
        link.deliver(JamStateFrame(state(a, b).copy(commonSalt = "salt")))
        runCurrent()
        assertTrue(joinedState(jam).commonGround.offered)
        assertFalse(joinedState(jam).commonGround.enabled) // off by default
        assertTrue(link.sent.none { it is JamCommonHashes })

        jam.setCommonGround(true)
        runCurrent()
        val sent = link.sent.filterIsInstance<JamCommonHashes>().single()
        assertEquals(setOf(hash("salt", a), hash("salt", b)), sent.hashes.toSet())

        link.deliver(JamCommonResult(2, listOf(hash("salt", b))))
        runCurrent()
        val ui = joinedState(jam).commonGround
        assertTrue(ui.ready)
        assertEquals(listOf(b), ui.songs)

        jam.setCommonGround(false)
        runCurrent()
        assertTrue((link.sent.last() as JamCommonHashes).hashes.isEmpty())
        assertTrue(joinedState(jam).commonGround.songs.isEmpty())
    }

    @Test fun guestIgnoresAnOfferWithoutASaltAndNeverSendsToAHostThatDidNotOffer() = runTest {
        val jam = controller(listOf(a))
        val link = joined(jam)
        jam.setCommonGround(true) // opted in before the host offers anything
        link.deliver(JamStateFrame(state(a)))
        runCurrent()
        assertFalse(joinedState(jam).commonGround.offered)
        assertTrue(link.sent.none { it is JamCommonHashes })

        link.deliver(JamStateFrame(state(a).copy(commonSalt = "late")))
        runCurrent()
        assertEquals(setOf(hash("late", a)), link.sent.filterIsInstance<JamCommonHashes>().single().hashes.toSet())
    }
}

package de.yurtemre.sonora.jam

import de.yurtemre.sonora.shared.jam.JamError
import de.yurtemre.sonora.shared.jam.JamStateFrame
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A call, a voice message or an assistant takes the guest's audio for a moment: the host's frames must not start the
 * music over it, and afterwards the guest is back where the host is, not where its own song stopped.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class JamInterruptionTest : JamControllerTestBase() {
    /** Playing A in sync, then interrupted at 10 s; two keepalives arrive meanwhile. Now is 90 s. */
    private suspend fun TestScope.interruptedGuest(): FakeLink {
        val link = joined(controller())
        link.deliver(JamStateFrame(state(a, b)))
        runCurrent()
        assertTrue(playback.player.value.isPlaying)
        advanceTimeBy(10_000)
        playback.interrupt()
        runCurrent()
        repeat(2) {
            advanceTimeBy(30_000)
            link.deliver(JamStateFrame(state(a, b, positionMs = testScheduler.currentTime)))
            runCurrent()
        }
        advanceTimeBy(20_000)
        return link
    }

    @Test fun theHostNeverStartsMusicOverACall() = runTest {
        interruptedGuest()
        assertTrue("never started over the call: ${playback.playAt}", playback.playAt.isEmpty())
        assertFalse(playback.player.value.isPlaying)
    }

    @Test fun afterACallThePlayerThatResumesByItselfJumpsToTheHost() = runTest {
        interruptedGuest()
        playback.endInterruption(resumes = true)
        runCurrent()
        assertEquals(90_000L, playback.position)
        assertTrue(playback.player.value.isPlaying)
    }

    @Test fun afterACallThePlayerThatStaysPausedStartsWhereTheHostIs() = runTest {
        interruptedGuest()
        playback.endInterruption(resumes = false)
        runCurrent()
        assertEquals(90_000L, playback.position)
        assertTrue(playback.player.value.isPlaying)
    }

    @Test fun aSongTheHostStartedDuringTheCallWaitsForItsEnd() = runTest {
        val link = interruptedGuest()
        link.deliver(JamStateFrame(state(a, b, index = 1)))
        runCurrent()
        assertEquals(b, playback.player.value.currentSong)
        assertFalse(playback.player.value.isPlaying)
        advanceTimeBy(5_000)
        playback.endInterruption(resumes = false)
        runCurrent()
        assertTrue(playback.player.value.isPlaying)
        assertEquals(5_000L, playback.position)
    }

    @Test fun whenTheHostPausedDuringTheCallTheGuestIsPausedAfterIt() = runTest {
        val link = interruptedGuest()
        link.deliver(JamStateFrame(state(a, b, playing = false, positionMs = 80_000)))
        runCurrent()
        playback.endInterruption(resumes = true)
        runCurrent()
        assertFalse(playback.player.value.isPlaying)
        assertEquals(80_000L, playback.position)
    }

    @Test fun headphonesUnpluggedDuringTheCallStillKeepTheGuestPaused() = runTest {
        interruptedGuest()
        playback.systemPause()
        runCurrent()
        playback.endInterruption(resumes = false)
        runCurrent()
        assertFalse(playback.player.value.isPlaying)
    }

    @Test fun aCallThatEndsWhileTheConnectionIsDownWaitsForTheHost() = runTest {
        val link = interruptedGuest()
        val back = FakeLink(offsetMs = 0)
        connector.reconnects += back
        connector.reconnects.addFirst(JamError.HostGone) // the first try fails
        link.drop()
        runCurrent()
        playback.endInterruption(resumes = true)
        runCurrent()
        assertTrue("no jump on old news", playback.seeks.isEmpty())
        advanceTimeBy(5_000)
        back.deliver(JamStateFrame(state(a, b, positionMs = 100_000)))
        runCurrent()
        assertEquals(100_000L, playback.position)
        assertTrue(playback.player.value.isPlaying)
    }

    @Test fun aStartThatWasStillWaitingIsDroppedByTheCall() = runTest {
        val link = joined(controller())
        link.deliver(JamStateFrame(state(a, b, hostTimeMs = 500))) // starts in half a second
        runCurrent()
        playback.interrupt()
        advanceTimeBy(1_000)
        assertTrue(playback.playAt.isEmpty())
        playback.endInterruption(resumes = false)
        runCurrent()
        assertTrue(playback.player.value.isPlaying)
        assertEquals(500L, playback.position)
    }
}

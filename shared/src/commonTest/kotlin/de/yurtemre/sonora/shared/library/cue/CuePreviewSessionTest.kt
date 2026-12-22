package de.yurtemre.sonora.shared.library.cue

import de.yurtemre.sonora.shared.library.cue.CuePreviewSession.Tick
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CuePreviewSessionTest {
    private val original = CuePreviewTarget(1, CuePreviewKind.Original, 0)
    private val withCue = CuePreviewTarget(1, CuePreviewKind.WithCue, 10_000)

    @Test fun mainPlayingIsPausedAndResumedAfterTheLastPreview() {
        val s = CuePreviewSession()
        s.onMainActiveChanged(true)
        assertTrue(s.start(original, mainActiveNow = true))
        assertFalse(s.onMainActiveChanged(false)) // our own pause is not a start
        // Switching previews keeps the resume promise and does not pause again.
        assertFalse(s.start(withCue, mainActiveNow = false))
        assertTrue(s.isPlaying(1, CuePreviewKind.WithCue))
        assertTrue(s.stop())
        assertNull(s.active)
        // Our own resume while no preview plays is not an interruption.
        assertFalse(s.onMainActiveChanged(true))
    }

    @Test fun mainNotPlayingIsNeverResumed() {
        val s = CuePreviewSession()
        assertFalse(s.start(original, mainActiveNow = false))
        assertFalse(s.stop())
    }

    @Test fun anInterruptionNeverResumesMain() {
        val s = CuePreviewSession()
        s.start(original, mainActiveNow = true)
        s.interrupt() // focus loss, external pause or a playback error
        assertNull(s.active)
        assertFalse(s.resumeMain)
        assertFalse(s.stop())
    }

    @Test fun startingMainDuringAPreviewStopsItAndLeavesMainAlone() {
        val s = CuePreviewSession()
        s.onMainActiveChanged(true)
        s.start(original, mainActiveNow = true)
        s.onMainActiveChanged(false)
        assertTrue(s.onMainActiveChanged(true))
        assertNull(s.active)
        assertFalse(s.stop())
    }

    @Test fun aPreviewStartedWhileMainIsStillResumingPausesMainAndKeepsPlaying() {
        val s = CuePreviewSession()
        s.onMainActiveChanged(true)
        s.start(original, mainActiveNow = true)
        s.onMainActiveChanged(false)
        assertTrue(s.stop()) // main is asked to resume, but has not reported it yet
        assertTrue(s.start(withCue, mainActiveNow = false)) // so it must be paused again
        assertFalse(s.onMainActiveChanged(true)) // the late report of our own resume
        assertFalse(s.onMainActiveChanged(false))
        assertTrue(s.isPlaying(1, CuePreviewKind.WithCue))
        // A real start by the user still wins.
        assertTrue(s.onMainActiveChanged(true))
        assertNull(s.active)
    }

    @Test fun mainStillResumesAfterAPreviewStartedDuringTheResume() {
        val s = CuePreviewSession()
        s.start(original, mainActiveNow = true)
        s.stop()
        s.start(withCue, mainActiveNow = false)
        assertTrue(s.stop())
    }

    @Test fun aReportedResumeIsNoLongerPending() {
        val s = CuePreviewSession()
        s.onMainActiveChanged(true)
        s.start(original, mainActiveNow = true)
        s.onMainActiveChanged(false)
        s.stop()
        s.onMainActiveChanged(true)
        s.onMainActiveChanged(false) // the user paused main
        assertFalse(s.start(withCue, mainActiveNow = false))
        assertFalse(s.stop())
    }

    @Test fun aPauseByTheUserAfterAVeryShortPreviewIsKept() {
        val s = CuePreviewSession()
        s.onMainActiveChanged(true)
        s.start(original, mainActiveNow = true)
        assertTrue(s.stop()) // before main reported our pause
        s.onMainActiveChanged(false) // the user pauses main later
        assertFalse(s.start(withCue, mainActiveNow = false))
        assertFalse(s.stop())
    }

    @Test fun mainActiveButNotYetReportedIsNotTakenForAUserStart() {
        val s = CuePreviewSession()
        assertTrue(s.start(original, mainActiveNow = true))
        assertFalse(s.onMainActiveChanged(true))
        assertEquals(original, s.active)
    }

    @Test fun tickEndsOnTimeEndOrExternalPause() {
        val s = CuePreviewSession()
        assertEquals(Tick.Idle, s.tick(0, playWhenReady = true, ended = false))
        s.start(withCue, mainActiveNow = false)
        assertEquals(Tick.Playing, s.tick(10_000, playWhenReady = true, ended = false)) // still buffering at the start
        assertEquals(0.5f, s.progress(16_000))
        assertEquals(Tick.Playing, s.tick(21_999, playWhenReady = true, ended = false))
        assertEquals(Tick.Finished, s.tick(22_000, playWhenReady = true, ended = false))
        assertEquals(Tick.Finished, s.tick(12_000, playWhenReady = true, ended = true))
        assertEquals(Tick.Interrupted, s.tick(12_000, playWhenReady = false, ended = false))
        assertEquals(1f, s.progress(40_000))
    }
}

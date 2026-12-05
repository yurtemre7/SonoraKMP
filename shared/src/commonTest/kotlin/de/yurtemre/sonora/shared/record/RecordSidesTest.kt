package de.yurtemre.sonora.shared.record

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecordSidesTest {
    private val min = 60_000L

    @Test fun noTracksHaveNoSideA() = assertEquals(0, RecordSides.sideACount(emptyList()))

    @Test fun oneTrackIsAllSideA() = assertEquals(1, RecordSides.sideACount(listOf(40 * min)))

    @Test fun twoTracksSplitOneAndOne() {
        assertEquals(1, RecordSides.sideACount(listOf(10 * min, 30 * min)))
        assertEquals(1, RecordSides.sideACount(listOf(30 * min, 10 * min)))
    }

    @Test fun evenAlbumSplitsInTheMiddle() = assertEquals(3, RecordSides.sideACount(List(6) { 4 * min }))

    @Test fun oddAlbumOfEqualTracksPutsTheExtraTrackOnSideB() {
        // 5 x 4 min: cutting after 2 (8 vs 12) or 3 (12 vs 8) is equally far from the middle; the earlier cut wins.
        assertEquals(2, RecordSides.sideACount(List(5) { 4 * min }))
    }

    @Test fun cutsNearHalfTheDurationNotHalfTheTrackCount() {
        // 1 long track then 5 short ones: total 40, half 20. After track 1 Side A is 20 min.
        assertEquals(1, RecordSides.sideACount(listOf(20 * min, 4 * min, 4 * min, 4 * min, 4 * min, 4 * min)))
        // 5 short then 1 long: the cut falls after the fifth.
        assertEquals(5, RecordSides.sideACount(listOf(4 * min, 4 * min, 4 * min, 4 * min, 4 * min, 20 * min)))
    }

    @Test fun aLongOpenerNeverLeavesSideAEmpty() {
        // Total 106, half 53: the opener is 100, nearest cut is still after one track (Side B must not be empty).
        assertEquals(1, RecordSides.sideACount(listOf(100 * min, 3 * min, 3 * min)))
        // And a long closer never empties Side B.
        assertEquals(2, RecordSides.sideACount(listOf(3 * min, 3 * min, 100 * min)))
    }

    @Test fun unknownDurationsSplitByTrackCount() {
        assertEquals(2, RecordSides.sideACount(listOf(0, 0, 0, 0)))
        assertEquals(3, RecordSides.sideACount(listOf(0, 0, 0, 0, 0)))
        assertEquals(1, RecordSides.sideACount(listOf(0, 0)))
    }

    @Test fun negativeDurationsCountAsZero() {
        assertEquals(2, RecordSides.sideACount(listOf(-5, 10 * min, 10 * min, -1)))
    }

    @Test fun neverSplitsAtTheEdgesForTwoOrMoreTracks() {
        for (n in 2..12) {
            val k = RecordSides.sideACount(List(n) { (it + 1) * min })
            assertTrue(k in 1 until n, "n=$n k=$k")
        }
    }

    @Test fun sessionMapsIndexesToSidesAndTrackNumbers() {
        val s = RecordSession(listOf(10, 11, 12, 13, 14), 2)
        assertEquals(RecordSide.A, s.sideAt(1))
        assertEquals(RecordSide.B, s.sideAt(2))
        assertNull(s.sideAt(5))
        assertNull(s.sideAt(-1))
        assertEquals(2, s.trackOnSide(1))
        assertEquals(1, s.trackOnSide(2))
        assertEquals(3, s.trackOnSide(4))
        assertEquals(0, s.trackOnSide(9))
        assertEquals(2, s.tracksOn(RecordSide.A))
        assertEquals(3, s.tracksOn(RecordSide.B))
    }

    @Test fun flipIsTheStepFromTheLastSideATrackToTheFirstSideBTrack() {
        val s = RecordSession(listOf(1, 2, 3, 4), 2)
        assertTrue(s.isFlip(1, 2))
        assertFalse(s.isFlip(0, 1))
        assertFalse(s.isFlip(2, 3))
        assertFalse(s.isFlip(3, 2)) // going back is not a flip
        assertFalse(s.isFlip(0, 2)) // a jump over the boundary is not either
        assertFalse(s.isFlip(-1, 2))
    }

    @Test fun oneTrackRecordHasNothingToFlip() {
        val s = RecordSession(listOf(1), 1)
        assertFalse(s.hasTwoSides)
        assertFalse(s.isFlip(0, 1))
        assertEquals(0, s.tracksOn(RecordSide.B))
    }
}

class RecordModeTrackerTest {
    private val ids = listOf(1L, 2L, 3L, 4L)
    private fun tracker(nowMs: Long = 0) = RecordModeTracker().also { it.begin(RecordSession(ids, 2), nowMs) }

    @Test fun showsSideAndTrackWhileTheQueueMatches() {
        val t = tracker()
        val v = t.onQueue(ids, 1, 100).view!!
        assertEquals(RecordSide.A, v.side)
        assertEquals(2, v.trackOnSide)
        assertEquals(2, v.tracksOnSide)
        assertFalse(v.flipPending)
    }

    @Test fun flipFiresOnceWhenSideAEnds() {
        val t = tracker()
        t.onQueue(ids, 0, 100)
        t.onQueue(ids, 1, 200)
        val flip = t.onQueue(ids, 2, 300)
        assertTrue(flip.flipStarted)
        assertTrue(flip.view!!.flipPending)
        assertEquals(RecordSide.B, flip.view!!.side)
        val again = t.onQueue(ids, 2, 400) // same state re-emitted
        assertFalse(again.flipStarted)
        assertTrue(again.view!!.flipPending)
    }

    @Test fun dismissingHidesTheCardAndLeavingTheFirstSideBTrackDoesToo() {
        val t = tracker()
        t.onQueue(ids, 1, 0)
        t.onQueue(ids, 2, 0)
        t.dismissFlip()
        assertFalse(t.onQueue(ids, 2, 0).view!!.flipPending)
        val t2 = tracker()
        t2.onQueue(ids, 1, 0)
        t2.onQueue(ids, 2, 0)
        assertFalse(t2.onQueue(ids, 3, 0).view!!.flipPending)
    }

    @Test fun startingOnSideBDoesNotFlip() {
        val t = tracker()
        assertFalse(t.onQueue(ids, 2, 0).flipStarted)
        assertFalse(t.onQueue(ids, 3, 0).flipStarted)
    }

    @Test fun aStaleQueueBeforeTheAlbumLoadsDoesNotEndTheSession() {
        val t = tracker(nowMs = 1_000)
        assertNull(t.onQueue(listOf(9L, 8L), 0, 1_500).view)
        assertEquals(RecordSide.A, t.onQueue(ids, 0, 2_000).view!!.side)
    }

    @Test fun anotherQueueAfterItLoadedEndsItForGood() {
        val t = tracker()
        t.onQueue(ids, 0, 100)
        assertNull(t.onQueue(listOf(9L), 0, 200).view)
        assertNull(t.onQueue(ids, 0, 300).view) // the same album played normally later: no sides
    }

    @Test fun anArmedSessionThatNeverLoadsExpires() {
        val t = tracker(nowMs = 0)
        assertNull(t.onQueue(listOf(9L), 0, RecordModeTracker.ARM_WINDOW_MS + 1).view)
        assertNull(t.onQueue(ids, 0, RecordModeTracker.ARM_WINDOW_MS + 2).view)
    }

    @Test fun noSessionNoView() {
        assertNull(RecordModeTracker().onQueue(ids, 0, 0).view)
    }
}

package de.yurtemre.sonora.ui.components

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The pure decisions behind the fast scroller drag and the mini player swipes. */
class GestureMathTest {
    // ---- FastScroller: finger position → item and section ----

    private val thumb = 48f
    private val track = 952f // a 1000 px tall scroller minus the thumb
    private val starts = listOf(0, 10, 50, 90) // four sections over 100 items

    private fun target(y: Float, total: Int = 100) = fastScrollTarget(y, thumb, track, total, starts)

    @Test fun thumbCentreFollowsTheFinger() {
        assertEquals(FastScrollTarget(0f, 0, 0), target(thumb / 2))
        assertEquals(FastScrollTarget(1f, 99, 3), target(thumb / 2 + track))
        val mid = target(thumb / 2 + track / 2)!!
        assertEquals(0.5f, mid.fraction)
        assertEquals(50, mid.index) // 0.5 * 99 = 49.5 rounds up
        assertEquals(2, mid.section)
    }

    @Test fun dragsPastTheEndsClamp() {
        assertEquals(FastScrollTarget(0f, 0, 0), target(-500f))
        assertEquals(FastScrollTarget(1f, 99, 3), target(5_000f))
    }

    @Test fun sectionIsTheLastOneStartingAtOrBeforeTheItem() {
        fun yFor(index: Int) = thumb / 2 + track * index / 99f
        assertEquals(0, target(yFor(9))!!.section)
        assertEquals(1, target(yFor(10))!!.section)
        assertEquals(1, target(yFor(49))!!.section)
        assertEquals(2, target(yFor(50))!!.section)
    }

    @Test fun anEmptyListHasNoTarget() {
        assertNull(target(100f, total = 0))
    }

    @Test fun aSingleItemAlwaysLandsOnIt() {
        assertEquals(0, target(900f, total = 1)!!.index)
    }

    @Test fun itemsBeforeTheFirstSectionCountAsTheFirstSection() {
        // a header row before the first bin: starts begin at 1
        assertEquals(0, fastScrollTarget(0f, thumb, track, 100, listOf(1, 40))!!.section)
    }

    // ---- MiniPlayer: horizontal swipe ----

    private val threshold = 56f
    private val fling = 800f

    private fun swipe(dx: Float, v: Float = 0f, canNext: Boolean = true, canPrev: Boolean = true) =
        miniSwipeRelease(dx, v, threshold, fling, canNext, canPrev)

    @Test fun swipePastTheThresholdSkips() {
        assertEquals(MiniSwipe.Next, swipe(-57f))
        assertEquals(MiniSwipe.Previous, swipe(57f))
    }

    @Test fun shortSlowSwipeSnapsBack() {
        assertEquals(MiniSwipe.None, swipe(-56f))
        assertEquals(MiniSwipe.None, swipe(56f))
        assertEquals(MiniSwipe.None, swipe(0f))
    }

    @Test fun flingSkipsEvenWhenShort() {
        assertEquals(MiniSwipe.Next, swipe(-5f, v = -801f))
        assertEquals(MiniSwipe.Previous, swipe(5f, v = 801f))
        assertEquals(MiniSwipe.None, swipe(-5f, v = -800f))
    }

    @Test fun noSkipTowardsASideThatCannotSkip() {
        assertEquals(MiniSwipe.None, swipe(-200f, canNext = false))
        assertEquals(MiniSwipe.None, swipe(200f, canPrev = false))
        assertEquals(MiniSwipe.Previous, swipe(200f, canNext = false))
    }

    @Test fun nextWinsWhenAFarDragIsFlungBack() {
        assertEquals(MiniSwipe.Next, swipe(-200f, v = 2_000f))
        assertEquals(MiniSwipe.Previous, swipe(-200f, v = 2_000f, canNext = false))
    }

    @Test fun rubberBandTowardsABlockedSide() {
        assertEquals(-10f, miniSwipeDelta(0f, -10f, canNext = true, canPrev = true))
        assertEquals(-2.5f, miniSwipeDelta(0f, -10f, canNext = false, canPrev = true))
        assertEquals(2.5f, miniSwipeDelta(0f, 10f, canNext = true, canPrev = false))
        // moving back from the blocked side towards the centre is still damped until the offset crosses zero
        assertEquals(10f, miniSwipeDelta(-30f, 10f, canNext = false, canPrev = true) * 4f)
        assertEquals(40f, miniSwipeDelta(-30f, 40f, canNext = false, canPrev = true))
    }

    // ---- MiniPlayer: vertical drag ----

    private fun vertical(total: Float, v: Float = 0f, startedExpand: Boolean = false) =
        miniVerticalRelease(total, v, threshold, fling, startedExpand)

    @Test fun dragDownPastTheThresholdCloses() {
        assertEquals(MiniVerticalRelease.Close, vertical(57f))
        assertEquals(MiniVerticalRelease.None, vertical(56f))
    }

    @Test fun flingDownClosesEvenWhenShort() {
        assertEquals(MiniVerticalRelease.Close, vertical(4f, v = 801f))
        assertEquals(MiniVerticalRelease.None, vertical(4f, v = 800f))
        assertEquals(MiniVerticalRelease.None, vertical(0f, v = 5_000f)) // no downward travel at all
    }

    @Test fun dragUpHandsTheReleaseToNowPlaying() {
        assertEquals(MiniVerticalRelease.Settle, vertical(-1f))
        assertEquals(MiniVerticalRelease.Settle, vertical(-300f, v = 2_000f))
    }

    @Test fun anExpandDraggedBackDownStillSettlesUnlessItCloses() {
        assertEquals(MiniVerticalRelease.Settle, vertical(20f, startedExpand = true))
        assertEquals(MiniVerticalRelease.Close, vertical(100f, startedExpand = true))
    }
}

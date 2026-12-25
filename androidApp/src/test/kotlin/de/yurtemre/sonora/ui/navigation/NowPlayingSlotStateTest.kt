package de.yurtemre.sonora.ui.navigation

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The pull-down / drag-up gesture maths of the Now Playing overlay (thresholds, fling, clamping). */
@OptIn(ExperimentalCoroutinesApi::class)
class NowPlayingSlotStateTest {
    /** Frames tick 16 ms apart and arrive immediately, so animations run to their end without a device. */
    private class ImmediateClock : MonotonicFrameClock {
        private var nanos = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            nanos += 16_000_000L
            return onFrame(nanos)
        }
    }

    private fun TestScope.slot(expanded: Boolean): NowPlayingSlotState {
        val state = NowPlayingSlotState(expanded, backgroundScope + ImmediateClock())
        state.heightPx = 1_000f
        return state
    }

    private val fling = 600f

    @Test fun startsCollapsedOrExpanded() = runTest {
        assertEquals(0f, slot(false).fraction)
        assertFalse(slot(false).visible)
        assertEquals(1f, slot(true).fraction)
        assertTrue(slot(true).visible)
    }

    @Test fun draggingUpGrowsTheFractionAndMakesTheOverlayVisible() = runTest {
        val s = slot(false)
        s.dragBy(-250f)
        runCurrent()
        near(0.25f, s.fraction)
        assertTrue(s.visible)
        s.dragBy(-250f)
        runCurrent()
        near(0.5f, s.fraction)
    }

    @Test fun draggingDownShrinksTheFractionAndClampsAtTheEnds() = runTest {
        val s = slot(true)
        s.dragBy(300f)
        runCurrent()
        near(0.7f, s.fraction)
        s.dragBy(5_000f)
        runCurrent()
        near(0f, s.fraction)
        s.dragBy(-5_000f)
        runCurrent()
        near(1f, s.fraction)
    }

    @Test fun slowReleaseBelowHalfCollapses() = runTest {
        val s = slot(true)
        s.dragBy(600f) // fraction 0.4
        runCurrent()
        s.settle(velocityPx = 0f, flingThresholdPx = fling)
        assertFalse(s.expanded)
        runCurrent()
        assertEquals(0f, s.fraction)
        assertFalse(s.visible)
    }

    @Test fun slowReleaseAboveHalfExpands() = runTest {
        val s = slot(false)
        s.dragBy(-600f) // fraction 0.6
        runCurrent()
        s.settle(velocityPx = 0f, flingThresholdPx = fling)
        assertTrue(s.expanded)
        runCurrent()
        assertEquals(1f, s.fraction)
    }

    @Test fun exactlyHalfwayCollapses() = runTest {
        // progress > 0.5 is required to expand, so a release exactly at the middle collapses
        val s = slot(false)
        s.dragBy(-500f)
        runCurrent()
        s.settle(0f, fling)
        assertFalse(s.expanded)
    }

    @Test fun flingDownCollapsesEvenWhenMostlyOpen() = runTest {
        val s = slot(true)
        s.dragBy(100f) // fraction 0.9
        runCurrent()
        s.settle(velocityPx = fling + 1, flingThresholdPx = fling)
        assertFalse(s.expanded)
    }

    @Test fun flingUpExpandsEvenWhenMostlyClosed() = runTest {
        val s = slot(false)
        s.dragBy(-100f) // fraction 0.1
        runCurrent()
        s.settle(velocityPx = -(fling + 1), flingThresholdPx = fling)
        assertTrue(s.expanded)
    }

    @Test fun aVelocityExactlyAtTheThresholdIsNotAFling() = runTest {
        val s = slot(true)
        s.dragBy(600f) // fraction 0.4
        runCurrent()
        s.settle(velocityPx = fling, flingThresholdPx = fling)
        assertFalse(s.expanded, "falls back to the nearer end (collapsed)")
        val t = slot(false)
        t.dragBy(-600f) // fraction 0.6
        runCurrent()
        t.settle(velocityPx = -fling, flingThresholdPx = fling)
        assertTrue(t.expanded)
    }

    @Test fun settingExpandedAnimatesToTheEnd() = runTest {
        val s = slot(false)
        s.expanded = true
        assertTrue(s.expanded)
        runCurrent()
        assertEquals(1f, s.fraction)
        s.expanded = false
        runCurrent()
        assertEquals(0f, s.fraction)
        assertFalse(s.visible)
    }

    @Test fun coversTheShellOnlyWhileFullyOpen() = runTest {
        val s = slot(false)
        assertFalse(s.covers)
        s.dragBy(-900f)
        runCurrent()
        assertFalse(s.covers, "still rising")
        s.settle(0f, fling)
        runCurrent()
        assertTrue(s.covers)
        s.backProgress = 0.1f
        assertFalse(s.covers, "predictive back shows what is behind")
        s.backProgress = 0f
        s.dragBy(10f)
        runCurrent()
        assertFalse(s.covers, "pulled down a little")
        s.expanded = false
        assertFalse(s.covers)
    }

    private fun near(expected: Float, actual: Float) = assertTrue(kotlin.math.abs(expected - actual) < 1e-4f, "expected $expected but was $actual")
}

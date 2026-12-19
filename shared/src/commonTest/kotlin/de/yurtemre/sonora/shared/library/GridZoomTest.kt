package de.yurtemre.sonora.shared.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GridZoomTest {
    @Test fun spreadMeansFewerColumns() {
        assertEquals(2, GridZoom.step(3, 1.5f))
        assertEquals(3, GridZoom.step(4, GridZoom.ZOOM_IN_THRESHOLD))
    }

    @Test fun pinchInMeansMoreColumns() {
        assertEquals(4, GridZoom.step(3, 0.5f))
        assertEquals(5, GridZoom.step(4, GridZoom.ZOOM_OUT_THRESHOLD))
    }

    @Test fun deadZoneKeepsColumns() {
        assertEquals(3, GridZoom.step(3, 1.0f))
        assertEquals(3, GridZoom.step(3, 1.2f))
        assertEquals(3, GridZoom.step(3, 0.9f))
    }

    @Test fun clampsAtTheEnds() {
        assertEquals(2, GridZoom.step(2, 3f))
        assertEquals(5, GridZoom.step(5, 0.2f))
        assertEquals(5, GridZoom.step(9, 1.0f))
        assertEquals(2, GridZoom.step(0, 1.0f))
    }

    @Test fun normalizeKeepsAutoAndClamps() {
        assertEquals(GridZoom.AUTO, GridZoom.normalize(null))
        assertEquals(GridZoom.AUTO, GridZoom.normalize(0))
        assertEquals(2, GridZoom.normalize(1))
        assertEquals(2, GridZoom.normalize(-4))
        assertEquals(4, GridZoom.normalize(4))
        assertEquals(5, GridZoom.normalize(99))
    }

    @Test fun isStepMatchesThresholds() {
        assertFalse(GridZoom.isStep(1f))
        assertTrue(GridZoom.isStep(1.3f))
        assertTrue(GridZoom.isStep(0.7f))
    }

    @Test fun thresholdsAreInclusiveAndJustInsideIsDead() {
        assertTrue(GridZoom.isStep(GridZoom.ZOOM_IN_THRESHOLD))
        assertTrue(GridZoom.isStep(GridZoom.ZOOM_OUT_THRESHOLD))
        assertFalse(GridZoom.isStep(GridZoom.ZOOM_IN_THRESHOLD - 0.001f))
        assertFalse(GridZoom.isStep(GridZoom.ZOOM_OUT_THRESHOLD + 0.001f))
        assertEquals(3, GridZoom.step(3, GridZoom.ZOOM_IN_THRESHOLD - 0.001f))
        assertEquals(3, GridZoom.step(3, GridZoom.ZOOM_OUT_THRESHOLD + 0.001f))
    }

    @Test fun stepAndIsStepAgree() {
        for (scale in listOf(0.1f, 0.5f, 0.79f, 0.8f, 0.81f, 1f, 1.24f, 1.25f, 1.26f, 4f)) {
            assertEquals(GridZoom.isStep(scale), GridZoom.step(3, scale) != 3, "scale $scale")
        }
    }

    @Test fun degenerateScalesNeverStepOrCrash() {
        assertEquals(3, GridZoom.step(3, Float.NaN))
        assertFalse(GridZoom.isStep(Float.NaN))
        assertEquals(4, GridZoom.step(3, 0f)) // fingers collapsed onto each other: pinch in
        assertEquals(2, GridZoom.step(3, Float.POSITIVE_INFINITY))
    }

    @Test fun oneLongPinchStepsMoreThanOnceBecauseTheAccumulatorRestarts() {
        // the pinch gesture multiplies per-frame zooms and resets to 1 after each step
        var columns = 5
        var scale = 1f
        var steps = 0
        repeat(60) {
            scale *= 1.02f
            if (GridZoom.isStep(scale)) { columns = GridZoom.step(columns, scale); scale = 1f; steps++ }
        }
        assertEquals(5, steps) // 1.02^11 = 1.243 stays inside, 1.02^12 = 1.268 steps: one step per 12 frames
        assertEquals(GridZoom.MIN, columns) // 5 -> 4 -> 3 -> 2, then the last two steps are clamped
    }

    @Test fun backAndForthInsideTheDeadZoneNeverSteps() {
        var scale = 1f
        repeat(100) { i ->
            scale *= if (i % 2 == 0) 1.1f else 1f / 1.1f
            assertFalse(GridZoom.isStep(scale))
        }
    }

    @Test fun normalizeIsIdempotent() {
        for (v in listOf(null, -1, 0, 1, 2, 3, 5, 6, Int.MAX_VALUE, Int.MIN_VALUE)) {
            assertEquals(GridZoom.normalize(v), GridZoom.normalize(GridZoom.normalize(v)))
        }
    }

    @Test fun listOrGridNormalizes() {
        assertEquals(GridZoom.LIST, GridZoom.normalizeListOrGrid(null))
        assertEquals(GridZoom.LIST, GridZoom.normalizeListOrGrid(0))
        assertEquals(2, GridZoom.normalizeListOrGrid(1))
        assertEquals(3, GridZoom.normalizeListOrGrid(3))
        assertEquals(5, GridZoom.normalizeListOrGrid(9))
    }

    @Test fun pinchInFromTheListGivesTwoColumns() {
        assertEquals(2, GridZoom.stepListOrGrid(GridZoom.LIST, 0.5f))
        assertEquals(3, GridZoom.stepListOrGrid(2, 0.5f))
        assertEquals(5, GridZoom.stepListOrGrid(5, 0.5f))
    }

    @Test fun spreadingFromTwoColumnsReturnsToTheList() {
        assertEquals(GridZoom.LIST, GridZoom.stepListOrGrid(2, 1.5f))
        assertEquals(GridZoom.LIST, GridZoom.stepListOrGrid(GridZoom.LIST, 1.5f))
        assertEquals(3, GridZoom.stepListOrGrid(4, 1.5f))
    }

    @Test fun listOrGridDeadZoneKeepsTheValue() {
        assertEquals(GridZoom.LIST, GridZoom.stepListOrGrid(GridZoom.LIST, 1.0f))
        assertEquals(4, GridZoom.stepListOrGrid(4, 1.1f))
    }

    @Test fun clampKeepsTheRangeAndClampsTheRest() {
        for (c in GridZoom.MIN..GridZoom.MAX) assertEquals(c, GridZoom.clamp(c))
        assertEquals(GridZoom.MIN, GridZoom.clamp(GridZoom.MIN - 1))
        assertEquals(GridZoom.MIN, GridZoom.clamp(Int.MIN_VALUE))
        assertEquals(GridZoom.MAX, GridZoom.clamp(GridZoom.MAX + 1))
        assertEquals(GridZoom.MAX, GridZoom.clamp(Int.MAX_VALUE))
    }

    @Test fun stepNeverLeavesTheRange() {
        for (c in -2..8) for (scale in listOf(0f, 0.5f, 1f, 2f)) {
            assertTrue(GridZoom.step(c, scale) in GridZoom.MIN..GridZoom.MAX, "step($c, $scale)")
        }
    }
}

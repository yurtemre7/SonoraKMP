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
}

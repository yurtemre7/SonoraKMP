package de.yurtemre.sonora.shared.audio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AbLoopStateTest {
    @Test
    fun setPointA_clampsWithinDuration_andIsNotYetActive() {
        val a = AbLoopState.setPointA(songId = 7L, positionMs = 15_000L, durationMs = 180_000L)
        assertEquals(7L, a.songId)
        assertEquals(15_000L, a.startMs)
        assertNull(a.endMs)
        assertFalse(a.isActive)

        val clamped = AbLoopState.setPointA(songId = 7L, positionMs = 999_000L, durationMs = 180_000L)
        assertEquals(180_000L, clamped.startMs)
    }

    @Test
    fun setPointB_activatesAndSwapsWhenBeforeA() {
        val a = AbLoopState.setPointA(songId = 1L, positionMs = 60_000L, durationMs = 200_000L)
        val swapped = AbLoopState.setPointB(a, positionMs = 20_000L, durationMs = 200_000L)
        assertNotNull(swapped)
        assertEquals(20_000L, swapped.startMs)
        assertEquals(60_000L, swapped.endMs)
        assertTrue(swapped.isActive)
        assertTrue(swapped.shouldLoopBack(60_000L))
        assertFalse(swapped.shouldLoopBack(59_999L))
    }

    @Test
    fun setPointB_enforcesMinimumSpan() {
        val a = AbLoopState.setPointA(songId = 1L, positionMs = 10_000L, durationMs = 200_000L)
        val b = AbLoopState.setPointB(a, positionMs = 10_100L, durationMs = 200_000L)
        assertNotNull(b)
        assertEquals(10_000L, b.startMs)
        assertEquals(10_500L, b.endMs)
    }

    @Test
    fun fromRange_rejectsTooShortRange() {
        assertNull(AbLoopState.fromRange(songId = 2L, aMs = 5_000L, bMs = 5_200L, durationMs = 100_000L))
        val valid = AbLoopState.fromRange(songId = 2L, aMs = 45_000L, bMs = 15_000L, durationMs = 100_000L)
        assertNotNull(valid)
        assertEquals(15_000L, valid.startMs)
        assertEquals(45_000L, valid.endMs)
    }

    @Test
    fun nudgeAAndB_respectBounds() {
        val loop = AbLoopState(songId = 3L, startMs = 10_000L, endMs = 11_000L)
        val nudgedA = AbLoopState.nudgeA(loop, deltaMs = 2_000L, durationMs = 60_000L)
        assertEquals(10_500L, nudgedA.startMs)

        val nudgedB = AbLoopState.nudgeB(loop, deltaMs = -2_000L, durationMs = 60_000L)
        assertEquals(10_500L, nudgedB.endMs)

        val clampedB = AbLoopState.nudgeB(loop, deltaMs = 99_000L, durationMs = 60_000L)
        assertEquals(60_000L, clampedB.endMs)
    }

    @Test
    fun fractionRange_computesNormalizedBounds() {
        val loop = AbLoopState(songId = 4L, startMs = 25_000L, endMs = 75_000L)
        assertEquals(0.25f to 0.75f, loop.fractionRange(100_000L))
        assertNull(loop.fractionRange(0L))
    }
}

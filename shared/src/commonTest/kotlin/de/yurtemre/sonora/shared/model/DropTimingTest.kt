package de.yurtemre.sonora.shared.model

import de.yurtemre.sonora.shared.model.SongMoment.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DropTimingTest {
    private val timing = DropTiming(listOf(SongMoment(20_000, Kind.Break), SongMoment(60_000, Kind.Drop), SongMoment(90_000, Kind.Maybe)))

    @Test fun buildsUpToADropAndBurstsWhenItLands() {
        assertEquals(0f, timing.buildUp(50_000))
        assertEquals(0.5f, timing.buildUp(56_000))
        assertNull(timing.sinceDrop(59_999))
        assertEquals(0f, timing.sinceDrop(60_000))
        assertEquals(0f, timing.buildUp(60_000))
        assertNull(timing.sinceDrop(62_000))
    }

    @Test fun theBurstTakesAsLongAtEverySpeed() {
        assertEquals(500f, timing.sinceDrop(61_000, speed = 2f))
        assertEquals(1_000f, timing.sinceDrop(60_500, speed = 0.5f))
    }

    @Test fun breaksAndUnsureDropsDoNothing() {
        assertEquals(0f, timing.buildUp(19_000))
        assertEquals(0f, timing.buildUp(89_000))
        assertNull(timing.sinceDrop(90_000))
        assertNull(timing.sinceDrop(20_000))
    }

    @Test fun whatTheUserMarkedCounts() {
        val found = listOf(SongMoment(60_000, Kind.Drop), SongMoment(90_000, Kind.Maybe))
        val marked = DropTiming(DropMarks().withDrop(90_000).withoutDrop(60_000).applyTo(found))
        assertNull(marked.sinceDrop(60_000))
        assertEquals(0f, marked.sinceDrop(90_000))
    }
}

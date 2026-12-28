package de.yurtemre.sonora.shared.queue

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RememberedPositionsTest {
    private val min = 60_000L

    @Test fun aFileIsLongFromTheThresholdOnAndNeverMeansNever() {
        assertFalse(ResumeRule.isLong(19 * min, 20))
        assertTrue(ResumeRule.isLong(20 * min, 20))
        assertFalse(ResumeRule.isLong(500 * min, 0))
    }

    @Test fun onlyPodcastsAreRememberedWhateverTheirLength() {
        assertEquals(PositionDecision.Ignore, ResumeRule.onLeave(30 * min, 90 * min, isPodcast = false))
        assertEquals(PositionDecision.Save(2 * min), ResumeRule.onLeave(2 * min, 4 * min, isPodcast = true))
        assertNull(ResumeRule.resumeFrom(30 * min, 90 * min, isPodcast = false))
        assertEquals(2 * min, ResumeRule.resumeFrom(2 * min, 4 * min, isPodcast = true))
    }

    @Test fun leaveSavesInTheMiddleIgnoresTheStartAndClearsNearTheEnd() {
        val d = 60 * min
        assertEquals(PositionDecision.Save(20 * min), ResumeRule.onLeave(20 * min, d, true))
        assertEquals(PositionDecision.Ignore, ResumeRule.onLeave(9_999, d, true))
        assertEquals(PositionDecision.Save(10_000), ResumeRule.onLeave(10_000, d, true))
        assertEquals(PositionDecision.Clear, ResumeRule.onLeave(d - 30_000, d, true))
        assertEquals(PositionDecision.Save(d - 30_001), ResumeRule.onLeave(d - 30_001, d, true))
        assertEquals(PositionDecision.Clear, ResumeRule.onLeave(d, d, true))
    }

    @Test fun resumeSkipsTinyAndFinishedPositions() {
        val d = 60 * min
        assertEquals(15 * min, ResumeRule.resumeFrom(15 * min, d, true))
        assertNull(ResumeRule.resumeFrom(null, d, true))
        assertNull(ResumeRule.resumeFrom(9_000, d, true))
        assertNull(ResumeRule.resumeFrom(d - 10_000, d, true))
        assertNull(ResumeRule.resumeFrom(15 * min, 15 * min + 1, true))
    }

    @Test fun optionsContainTheDefault() {
        assertTrue(ResumeRule.DEFAULT_THRESHOLD_MINUTES in ResumeRule.THRESHOLD_OPTIONS)
    }

    @Test fun lruDropsTheLeastRecentlyWrittenAndTouchRefreshes() {
        val p = RememberedPositions(capacity = 3)
        p.put("a", 1); p.put("b", 2); p.put("c", 3)
        p.put("a", 10) // a is now the newest
        p.put("d", 4)  // b is the oldest -> dropped
        assertNull(p["b"])
        assertEquals(listOf("c" to 3L, "a" to 10L, "d" to 4L), p.entries())
        p.remove("c")
        assertEquals(2, p.size)
    }

    @Test fun twoHundredEntriesByDefault() {
        val p = RememberedPositions()
        repeat(250) { p.put("p$it", it.toLong()) }
        assertEquals(200, p.size)
        assertNull(p["p49"])
        assertEquals(50L, p["p50"])
    }

    @Test fun jsonRoundTripKeepsOrderAndSurvivesGarbage() {
        val p = RememberedPositions(5)
        p.put("/a b/\"c\".mp3", 123); p.put("/x", 456)
        assertEquals(p.entries(), RememberedPositions.parse(p.toJson()))
        assertEquals(emptyList(), RememberedPositions.parse("{broken"))
        assertEquals(emptyList(), RememberedPositions.parse(null))
    }

    @Test fun mergeOlderKeepsCurrentEntriesNewest() {
        val p = RememberedPositions(3)
        p.put("a", 5)
        p.mergeOlder(listOf("x" to 1L, "a" to 99L, "y" to 2L))
        assertEquals(5L, p["a"])
        assertEquals(listOf("x" to 1L, "y" to 2L, "a" to 5L), p.entries())
        p.mergeOlder(listOf("z" to 7L, "w" to 8L))
        assertEquals(3, p.size)
        assertEquals("a", p.entries().last().first)
    }
}

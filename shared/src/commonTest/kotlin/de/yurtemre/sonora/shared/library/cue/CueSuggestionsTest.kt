package de.yurtemre.sonora.shared.library.cue

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CueSuggestionsTest {
    private val dur = 200_000L

    @Test fun threeSkipsWithinTwoSecondsSuggestTheMedian() {
        assertEquals(10_000L, CueSuggestions.suggestStart(listOf(9_000, 10_000, 11_500), dur))
    }

    @Test fun twoSkipsAreNotEnough() {
        assertNull(CueSuggestions.suggestStart(listOf(10_000, 10_500), dur))
    }

    @Test fun spreadSkipsDoNotCluster() {
        assertNull(CueSuggestions.suggestStart(listOf(5_000, 10_000, 15_000), dur))
    }

    @Test fun skipsAfterTwentyPercentAreIgnored() {
        assertNull(CueSuggestions.suggestStart(listOf(50_000, 50_500, 51_000), dur))
        assertEquals(40_000L, CueSuggestions.suggestStart(listOf(40_000, 40_000, 40_000, 90_000), dur))
    }

    @Test fun unknownDurationAndSkipsNearZeroGiveNothing() {
        assertNull(CueSuggestions.suggestStart(listOf(10_000, 10_000, 10_000), 0))
        assertNull(CueSuggestions.suggestStart(listOf(0, 300, 600), dur))
    }

    @Test fun theLargestClusterWins() {
        val skips = listOf(5_000L, 5_200, 5_400, 20_000, 20_100, 20_200, 20_300)
        assertEquals(20_200L, CueSuggestions.suggestStart(skips, dur))
    }
}

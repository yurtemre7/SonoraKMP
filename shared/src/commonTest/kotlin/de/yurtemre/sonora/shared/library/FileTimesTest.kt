package de.yurtemre.sonora.shared.library

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FileTimesTest {
    @Test fun wholeSecondsMeetExactTimesButExactTimesHaveToBeEqual() {
        assertTrue(sameFileTime(5_000, 5_321))
        assertTrue(sameFileTime(5_321, 5_000))
        assertFalse(sameFileTime(5_321, 5_322))
        assertFalse(sameFileTime(5_000, 6_000))
        assertTrue(sameFileTime(null, null))
        assertFalse(sameFileTime(null, 0))
    }
}

package de.yurtemre.sonora.ui.screens.jam

import org.junit.Assert.assertEquals
import org.junit.Test

class JamRecapSheetTest {
    @Test fun durationIsSplitForDisplay() {
        assertEquals(RecapDuration.UnderMinute, recapDuration(-5))
        assertEquals(RecapDuration.UnderMinute, recapDuration(59_999))
        assertEquals(RecapDuration.Minutes(1), recapDuration(60_000))
        assertEquals(RecapDuration.Minutes(59), recapDuration(59 * 60_000L + 59_000))
        assertEquals(RecapDuration.Hours(1, 0), recapDuration(60 * 60_000L))
        assertEquals(RecapDuration.Hours(2, 5), recapDuration((2 * 60 + 5) * 60_000L + 1))
    }
}

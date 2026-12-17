package de.yurtemre.sonora.ui.format

import org.junit.Test
import kotlin.test.assertEquals

class CompactDurationTest {
    private fun parts(s: Long) = DurationFormat.compactParts(s).map { it.unit to it.value }

    @Test fun daysKeepOnlyDaysAndHours() {
        // 1d 7h 48m 47s
        assertEquals(listOf(CompactUnit.DAYS to 1, CompactUnit.HOURS to 7), parts(86_400L + 7 * 3600 + 48 * 60 + 47))
    }

    @Test fun hoursKeepHoursAndMinutes() {
        assertEquals(listOf(CompactUnit.HOURS to 7, CompactUnit.MINUTES to 48), parts(7 * 3600L + 48 * 60 + 47))
    }

    @Test fun minutesKeepMinutesAndSeconds() {
        assertEquals(listOf(CompactUnit.MINUTES to 48, CompactUnit.SECONDS to 47), parts(48 * 60L + 47))
    }

    @Test fun belowAMinuteIsJustSeconds() {
        assertEquals(listOf(CompactUnit.SECONDS to 5), parts(5))
        assertEquals(listOf(CompactUnit.SECONDS to 0), parts(0))
    }

    @Test fun fewerThanASecondIsZeroSeconds() {
        // The header drops a total of 0 whole seconds (it filters on seconds, not milliseconds).
        assertEquals(listOf(CompactUnit.SECONDS to 0), parts(999 / 1000))
    }

    @Test fun keepsAZeroSecondUnitAndClampsNegatives() {
        assertEquals(listOf(CompactUnit.HOURS to 2, CompactUnit.MINUTES to 0), parts(2 * 3600L))
        assertEquals(listOf(CompactUnit.SECONDS to 0), parts(-10))
    }
}

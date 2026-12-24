package de.yurtemre.sonora.shared.stats

import de.yurtemre.sonora.shared.repo.api.PlayEventRecord
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ListeningDiaryTest {
    private val utc = TimeZone.UTC
    private val berlin = TimeZone.of("Europe/Berlin")
    private val auckland = TimeZone.of("Pacific/Auckland")
    private val la = TimeZone.of("America/Los_Angeles")

    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int, zone: TimeZone) =
        LocalDateTime(y, mo, d, h, mi).toInstant(zone).toEpochMilliseconds()

    private fun date(y: Int, m: Int, d: Int) = LocalDate(y, m, d)

    private fun ev(startedAt: Long, song: Long = 1) = PlayEventRecord(startedAt, song, startedAt, startedAt + 1, 1, 1, 0)

    @Test fun sameInstantLandsOnDifferentDaysPerZone() {
        val t = ms(2026, 6, 1, 23, 30, utc) // 01:30 on 2 June in Berlin (CEST), 11:30 on 2 June in Auckland
        assertEquals(date(2026, 6, 1), ListeningDiary.dayOf(t, utc))
        assertEquals(date(2026, 6, 2), ListeningDiary.dayOf(t, berlin))
        assertEquals(date(2026, 6, 2), ListeningDiary.dayOf(t, auckland))
        assertEquals(date(2026, 6, 1), ListeningDiary.dayOf(t, la))
    }

    @Test fun midnightBoundaryIsInclusiveExclusive() {
        val midnight = ms(2026, 3, 10, 0, 0, berlin)
        assertEquals(date(2026, 3, 10), ListeningDiary.dayOf(midnight, berlin))
        assertEquals(date(2026, 3, 9), ListeningDiary.dayOf(midnight - 1, berlin))
    }

    @Test fun springForwardDayIs23HoursAndFallBackDayIs25() {
        val spring = ListeningDiary.dayBoundsMs(date(2026, 3, 29), berlin) // CET -> CEST
        assertEquals(23L * 3_600_000, spring.second - spring.first)
        val fall = ListeningDiary.dayBoundsMs(date(2026, 10, 25), berlin) // CEST -> CET
        assertEquals(25L * 3_600_000, fall.second - fall.first)
        val normal = ListeningDiary.dayBoundsMs(date(2026, 5, 5), berlin)
        assertEquals(24L * 3_600_000, normal.second - normal.first)
    }

    @Test fun dayBoundsAreContiguousAcrossDst() {
        val a = ListeningDiary.dayBoundsMs(date(2026, 3, 28), berlin)
        val b = ListeningDiary.dayBoundsMs(date(2026, 3, 29), berlin)
        val c = ListeningDiary.dayBoundsMs(date(2026, 3, 30), berlin)
        assertEquals(a.second, b.first)
        assertEquals(b.second, c.first)
    }

    @Test fun ambiguousFallBackHourBucketsBothPlaysToTheSameDay() {
        // 02:30 happens twice on 2026-10-25 in Berlin.
        val first = ms(2026, 10, 25, 0, 30, utc) // 02:30 CEST
        val second = first + 3_600_000 // 02:30 CET
        assertEquals(date(2026, 10, 25), ListeningDiary.dayOf(first, berlin))
        assertEquals(date(2026, 10, 25), ListeningDiary.dayOf(second, berlin))
        assertEquals(mapOf(date(2026, 10, 25) to 2), ListeningDiary.playsPerDay(listOf(first, second), berlin))
    }

    @Test fun springGapDayRangeStillCoversTheWholeLocalDay() {
        // 02:30 does not exist on 2026-03-29 in Berlin.
        val (from, to) = ListeningDiary.dayBoundsMs(date(2026, 3, 29), berlin)
        assertEquals(date(2026, 3, 29), ListeningDiary.dayOf(from, berlin))
        assertEquals(date(2026, 3, 29), ListeningDiary.dayOf(to - 1, berlin))
        assertEquals(date(2026, 3, 30), ListeningDiary.dayOf(to, berlin))
    }

    @Test fun halfHourZoneBucketsAtLocalMidnight() {
        val kolkata = TimeZone.of("Asia/Kolkata") // +05:30
        val t = ms(2026, 1, 1, 18, 45, utc) // 00:15 on 2 Jan local
        assertEquals(date(2026, 1, 2), ListeningDiary.dayOf(t, kolkata))
    }

    @Test fun playsPerDayCounts() {
        val e = listOf(ms(2026, 1, 1, 8, 0, utc), ms(2026, 1, 1, 9, 0, utc), ms(2026, 1, 2, 9, 0, utc))
        assertEquals(mapOf(date(2026, 1, 1) to 2, date(2026, 1, 2) to 1), ListeningDiary.playsPerDay(e, utc))
        assertTrue(ListeningDiary.playsPerDay(emptyList(), utc).isEmpty())
    }

    @Test fun streaksEmpty() {
        assertEquals(ListeningDiary.Streaks(0, 0), ListeningDiary.streaks(emptySet(), date(2026, 1, 1)))
    }

    @Test fun streaksLongestAndCurrent() {
        val days = setOf(date(2026, 1, 1), date(2026, 1, 2), date(2026, 1, 3), date(2026, 1, 10), date(2026, 1, 11))
        assertEquals(ListeningDiary.Streaks(2, 3), ListeningDiary.streaks(days, date(2026, 1, 11)))
        assertEquals(ListeningDiary.Streaks(2, 3), ListeningDiary.streaks(days, date(2026, 1, 12)), "yesterday keeps it alive")
        assertEquals(ListeningDiary.Streaks(0, 3), ListeningDiary.streaks(days, date(2026, 1, 13)), "two days off breaks it")
    }

    @Test fun streakCrossesMonthYearAndLeapDay() {
        val days = setOf(date(2023, 12, 31), date(2024, 1, 1), date(2024, 2, 28), date(2024, 2, 29), date(2024, 3, 1))
        assertEquals(3, ListeningDiary.streaks(days, date(2024, 3, 5)).longest)
        assertEquals(2, ListeningDiary.streaks(days - date(2024, 3, 1), date(2024, 3, 5)).longest)
    }

    @Test fun streakIgnoresFutureDays() {
        // A play dated after "today" (clock moved back) must not count as current.
        assertEquals(0, ListeningDiary.streaks(setOf(date(2026, 1, 5)), date(2026, 1, 1)).current)
    }

    @Test fun singleDayStreak() {
        assertEquals(ListeningDiary.Streaks(1, 1), ListeningDiary.streaks(setOf(date(2026, 1, 1)), date(2026, 1, 1)))
    }

    @Test fun heatGridShapeMondayStart() {
        val g = ListeningDiary.heatGrid(emptyMap(), 2026, DayOfWeek.MONDAY)
        // 1 Jan 2026 is a Thursday: the first column starts with 3 empty slots.
        assertEquals(53, g.weeks.size)
        assertTrue(g.weeks.all { it.size == 7 })
        assertEquals(listOf(null, null, null), g.weeks[0].take(3))
        assertEquals(date(2026, 1, 1), g.weeks[0][3]!!.date)
        assertEquals(365, g.weeks.flatten().filterNotNull().size)
        assertEquals(date(2026, 12, 31), g.weeks.last().filterNotNull().last().date)
    }

    @Test fun heatGridSundayStartAndLeapYear() {
        val g = ListeningDiary.heatGrid(emptyMap(), 2024, DayOfWeek.SUNDAY)
        assertEquals(366, g.weeks.flatten().filterNotNull().size)
        // 1 Jan 2024 is a Monday: one empty slot (Sunday) in the first column.
        assertNull(g.weeks[0][0])
        assertEquals(date(2024, 1, 1), g.weeks[0][1]!!.date)
    }

    @Test fun heatGridLevelsAndTotals() {
        val counts = mapOf(
            date(2026, 1, 1) to 1, date(2026, 1, 2) to 2, date(2026, 1, 3) to 3, date(2026, 1, 4) to 100,
            date(2025, 12, 31) to 50, // other year ignored
        )
        val g = ListeningDiary.heatGrid(counts, 2026)
        val byDate = g.weeks.flatten().filterNotNull().associateBy { it.date }
        assertEquals(listOf(1, 2, 3, 4), (1..4).map { byDate.getValue(date(2026, 1, it)).level })
        assertEquals(0, byDate.getValue(date(2026, 1, 5)).level)
        assertEquals(100, g.maxPlays)
        assertEquals(4, g.activeDays)
        assertEquals(106, g.totalPlays)
    }

    @Test fun heatGridSingleActiveDayIsTopLevel() {
        val g = ListeningDiary.heatGrid(mapOf(date(2026, 6, 1) to 7), 2026)
        assertEquals(4, g.weeks.flatten().filterNotNull().first { it.plays > 0 }.level)
    }

    @Test fun onThisDayListsPriorYearsNewestFirst() {
        assertEquals(
            listOf(date(2025, 11, 5), date(2024, 11, 5), date(2023, 11, 5)),
            ListeningDiary.onThisDayDates(date(2026, 11, 5), 2023),
        )
        assertTrue(ListeningDiary.onThisDayDates(date(2026, 11, 5), 2026).isEmpty())
        assertTrue(ListeningDiary.onThisDayDates(date(2026, 11, 5), 2030).isEmpty())
    }

    @Test fun onThisDayFeb29OnlyInLeapYears() {
        assertEquals(
            listOf(date(2024, 2, 29), date(2020, 2, 29)),
            ListeningDiary.onThisDayDates(date(2028, 2, 29), 2019),
        )
    }

    @Test fun topSongsRankAndTieBreak() {
        val events = listOf(ev(10, 5), ev(20, 6), ev(30, 6), ev(40, 7), ev(50, 5))
        assertEquals(
            listOf(ListeningDiary.SongPlays(5, 2), ListeningDiary.SongPlays(6, 2)),
            ListeningDiary.topSongs(events, 2),
        )
        assertTrue(ListeningDiary.topSongs(emptyList(), 3).isEmpty())
    }

    @Test fun earliestYearUsesZoneAndClamps() {
        val t = ms(2023, 12, 31, 23, 30, utc) // already 2024 in Berlin
        assertEquals(2024, ListeningDiary.earliestYear(t, berlin, 2026))
        assertEquals(2026, ListeningDiary.earliestYear(null, berlin, 2026))
        assertEquals(2026, ListeningDiary.earliestYear(ms(2030, 1, 1, 0, 0, utc), utc, 2026))
    }

    @Test fun playsLeavesOutSkippedSongs() {
        fun e(id: Long, playedMs: Long, reason: PlayEndReason) = PlayEventRecord(id, 1, id, id + playedMs, playedMs, playedMs, reason.code)
        val events = listOf(e(1, 2_000, PlayEndReason.Skipped), e(2, 90_000, PlayEndReason.Seeked), e(3, 100_000, PlayEndReason.Completed))
        assertEquals(listOf(2L, 3L), ListeningDiary.plays(events) { 100_000 }.map { it.id })
        assertEquals(listOf(3L), ListeningDiary.plays(events) { null }.map { it.id }, "a song no longer in the library")
    }
}

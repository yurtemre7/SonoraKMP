package de.yurtemre.sonora.shared.alarm

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class AlarmScheduleTest {
    private val utc = TimeZone.UTC
    private val berlin = TimeZone.of("Europe/Berlin")

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilliseconds()

    private fun alarm(h: Int, m: Int, days: Int = 0, id: String = "a", enabled: Boolean = true, snooze: Int = 9) =
        Alarm(id = id, hour = h, minute = m, repeatDays = days, enabled = enabled, snoozeMinutes = snooze)

    @Test
    fun onceRingsTodayWhenTheTimeIsStillAhead() {
        // 2026-12-07 is a Monday.
        assertEquals(ms("2026-12-07T07:30:00Z"), AlarmSchedule.nextFire(alarm(7, 30), ms("2026-12-07T06:00:00Z"), utc))
    }

    @Test
    fun onceRingsTomorrowWhenTheTimeHasPassed() {
        assertEquals(ms("2026-12-08T07:30:00Z"), AlarmSchedule.nextFire(alarm(7, 30), ms("2026-12-07T08:00:00Z"), utc))
    }

    @Test
    fun theFireTimeIsStrictlyAfterNow() {
        val at = ms("2026-12-07T07:30:00Z")
        assertEquals(ms("2026-12-08T07:30:00Z"), AlarmSchedule.nextFire(alarm(7, 30), at, utc))
        assertEquals(at, AlarmSchedule.nextFire(alarm(7, 30), at - 1, utc))
    }

    @Test
    fun disabledAlarmNeverFires() {
        assertNull(AlarmSchedule.nextFire(alarm(7, 30, enabled = false), 0, utc))
    }

    @Test
    fun repeatDaysPickTheNextMatchingDay() {
        val weekdays = alarm(6, 45, AlarmDays.WEEKDAYS)
        // Friday evening -> Monday morning.
        assertEquals(ms("2026-12-07T06:45:00Z"), AlarmSchedule.nextFire(weekdays, ms("2026-12-04T20:00:00Z"), utc))
        // Saturday and Sunday are skipped as well.
        assertEquals(ms("2026-12-07T06:45:00Z"), AlarmSchedule.nextFire(weekdays, ms("2026-12-06T10:00:00Z"), utc))
        // Monday before the time: today.
        assertEquals(ms("2026-12-07T06:45:00Z"), AlarmSchedule.nextFire(weekdays, ms("2026-12-07T05:00:00Z"), utc))
        // Monday after the time: Tuesday.
        assertEquals(ms("2026-12-08T06:45:00Z"), AlarmSchedule.nextFire(weekdays, ms("2026-12-07T07:00:00Z"), utc))
    }

    @Test
    fun aSingleRepeatDayRingsOnceAWeekAfterItRang() {
        val monday = alarm(9, 0, AlarmDays.bit(DayOfWeek.MONDAY))
        assertEquals(ms("2026-12-14T09:00:00Z"), AlarmSchedule.nextFire(monday, ms("2026-12-07T09:00:00Z"), utc))
    }

    @Test
    fun everyDayRollsOverMonthAndYear() {
        val daily = alarm(0, 5, AlarmDays.ALL)
        assertEquals(ms("2027-01-01T00:05:00Z"), AlarmSchedule.nextFire(daily, ms("2026-12-31T12:00:00Z"), utc))
    }

    @Test
    fun leapDayIsReached() {
        val daily = alarm(8, 0, AlarmDays.ALL)
        assertEquals(ms("2028-02-29T08:00:00Z"), AlarmSchedule.nextFire(daily, ms("2028-02-28T09:00:00Z"), utc))
    }

    @Test
    fun theClockFaceFollowsTheZone() {
        // 07:30 in Berlin in winter (UTC+1) is 06:30 UTC.
        assertEquals(ms("2026-12-08T06:30:00Z"), AlarmSchedule.nextFire(alarm(7, 30), ms("2026-12-07T08:00:00Z"), berlin))
    }

    @Test
    fun springForwardGapMovesTheAlarmIntoTheNewOffset() {
        // 2026-03-29: Berlin jumps from 02:00 to 03:00, so 02:30 does not exist and rings as 03:30 CEST = 01:30 UTC.
        val a = alarm(2, 30, AlarmDays.ALL)
        assertEquals(ms("2026-03-29T01:30:00Z"), AlarmSchedule.nextFire(a, ms("2026-03-28T12:00:00Z"), berlin))
    }

    @Test
    fun theDayAfterSpringForwardRingsAtTheNewOffset() {
        // 07:00 CET the day before is 06:00 UTC; after the change 07:00 CEST is 05:00 UTC.
        val a = alarm(7, 0, AlarmDays.ALL)
        assertEquals(ms("2026-03-28T06:00:00Z"), AlarmSchedule.nextFire(a, ms("2026-03-27T12:00:00Z"), berlin))
        assertEquals(ms("2026-03-29T05:00:00Z"), AlarmSchedule.nextFire(a, ms("2026-03-28T12:00:00Z"), berlin))
    }

    @Test
    fun autumnOverlapRingsOnlyOnceAtTheFirstOccurrence() {
        // 2026-10-25: Berlin goes 03:00 CEST -> 02:00 CET, so 02:30 happens twice; the first is 00:30 UTC.
        val a = alarm(2, 30, AlarmDays.ALL)
        val first = AlarmSchedule.nextFire(a, ms("2026-10-24T12:00:00Z"), berlin)
        assertEquals(ms("2026-10-25T00:30:00Z"), first)
        // After it rang, the next one is the following day (02:30 CET = 01:30 UTC), not the second 02:30.
        assertEquals(ms("2026-10-26T01:30:00Z"), AlarmSchedule.nextFire(a, first!!, berlin))
    }

    @Test
    fun aTimeZoneChangeRecomputesFromTheSameInstant() {
        val a = alarm(7, 0, AlarmDays.ALL)
        val now = ms("2026-12-07T05:00:00Z")
        assertEquals(ms("2026-12-07T07:00:00Z"), AlarmSchedule.nextFire(a, now, utc))
        assertEquals(ms("2026-12-07T06:00:00Z"), AlarmSchedule.nextFire(a, now, berlin)) // 07:00 in Berlin is an hour earlier in UTC
    }

    @Test
    fun outOfRangeFieldsAreClamped() {
        val a = Alarm(id = "x", hour = 99, minute = -5, repeatDays = 0)
        assertEquals(ms("2026-12-07T23:00:00Z"), AlarmSchedule.nextFire(a, ms("2026-12-07T10:00:00Z"), utc))
    }

    @Test
    fun nextPicksTheEarliestAlarm() {
        val data = AlarmsData(listOf(alarm(9, 0, id = "late"), alarm(7, 0, id = "early"), alarm(6, 0, id = "off", enabled = false)))
        val n = AlarmSchedule.next(data, ms("2026-12-07T05:00:00Z"), utc)!!
        assertEquals("early", n.alarmId)
        assertEquals(ms("2026-12-07T07:00:00Z"), n.atMs)
        assertEquals(false, n.isSnooze)
    }

    @Test
    fun nextIsNullWithoutEnabledAlarms() {
        assertNull(AlarmSchedule.next(AlarmsData(), 0, utc))
        assertNull(AlarmSchedule.next(AlarmsData(listOf(alarm(7, 0, enabled = false))), 0, utc))
    }

    @Test
    fun aSnoozeBeforeTheNextRegularFireWins() {
        val now = ms("2026-12-07T07:00:00Z")
        val data = AlarmSchedule.snooze(AlarmsData(listOf(alarm(7, 0, AlarmDays.ALL, snooze = 10))), "a", now)
        val n = AlarmSchedule.next(data, now, utc)!!
        assertEquals(ms("2026-12-07T07:10:00Z"), n.atMs)
        assertTrue(n.isSnooze)
    }

    @Test
    fun aSnoozeAfterTheNextRegularFireLosesToIt() {
        // A one-hour snooze started at 06:30 would end after the 07:00 alarm... which is a different fire; the earlier wins.
        val a = alarm(7, 0, AlarmDays.ALL, snooze = 60)
        val now = ms("2026-12-07T06:30:00Z")
        val n = AlarmSchedule.next(AlarmSchedule.snooze(AlarmsData(listOf(a)), "a", now), now, utc)!!
        assertEquals(ms("2026-12-07T07:00:00Z"), n.atMs)
        assertEquals(false, n.isSnooze)
    }

    @Test
    fun snoozeMinutesAreClamped() {
        assertEquals(60_000L, AlarmSchedule.snoozeUntil(0, 0))
        assertEquals(60 * 60_000L, AlarmSchedule.snoozeUntil(0, 500))
        assertEquals(9 * 60_000L, AlarmSchedule.snoozeUntil(0, 9))
    }

    @Test
    fun snoozeOfAnUnknownAlarmIsIgnored() {
        val data = AlarmsData(listOf(alarm(7, 0)))
        assertEquals(data, AlarmSchedule.snooze(data, "nope", 0))
    }

    @Test
    fun aSnoozeThatCameDueWhilePoweredOffStillRingsWithinTheGrace() {
        val data = AlarmsData(listOf(alarm(7, 0, AlarmDays.ALL)), mapOf("a" to ms("2026-12-07T07:00:00Z")))
        val soon = AlarmSchedule.next(data, ms("2026-12-07T07:05:00Z"), utc)!!
        assertTrue(soon.isSnooze)
        assertEquals(ms("2026-12-07T07:00:00Z"), soon.atMs) // in the past: the system fires it at once
        val late = AlarmSchedule.next(data, ms("2026-12-07T07:30:00Z"), utc)!!
        assertEquals(false, late.isSnooze)
    }

    @Test
    fun afterFireSwitchesOffAOneOffAlarmAndKeepsARepeatingOne() {
        val data = AlarmsData(listOf(alarm(7, 0, id = "once"), alarm(7, 0, AlarmDays.ALL, id = "daily")))
        val after = AlarmSchedule.afterFire(data, "once", 0)
        assertEquals(false, after.alarm("once")!!.enabled)
        assertEquals(true, after.alarm("daily")!!.enabled)
        assertEquals(true, AlarmSchedule.afterFire(data, "daily", 0).alarm("daily")!!.enabled)
    }

    @Test
    fun afterFireClearsItsSnoozeAndDropsStaleOnes() {
        val now = ms("2026-12-07T12:00:00Z")
        val data = AlarmsData(
            listOf(alarm(7, 0, AlarmDays.ALL, id = "a"), alarm(8, 0, AlarmDays.ALL, id = "b"), alarm(9, 0, AlarmDays.ALL, id = "c")),
            mapOf("a" to now + 1000, "b" to now + 2000, "c" to now - AlarmSchedule.SNOOZE_GRACE_MS - 1, "gone" to now + 5000),
        )
        assertEquals(mapOf("b" to now + 2000), AlarmSchedule.afterFire(data, "a", now).snoozes)
    }

    @Test
    fun aOneOffAlarmThatRangIsNoLongerScheduled() {
        val data = AlarmsData(listOf(alarm(7, 0)))
        val now = ms("2026-12-07T07:00:00Z")
        assertNull(AlarmSchedule.next(AlarmSchedule.afterFire(data, "a", now), now, utc))
    }

    @Test
    fun aSnoozedOneOffAlarmStillSchedulesAndFiresAfterBeingDisabledByAfterFire() {
        val data = AlarmsData(listOf(alarm(7, 0, id = "once", snooze = 9)))
        val fireAt = ms("2026-12-07T07:00:00Z")
        val after = AlarmSchedule.afterFire(data, "once", fireAt)
        assertEquals(false, after.alarm("once")!!.enabled)

        val snoozed = AlarmSchedule.snooze(after, "once", fireAt)
        val next = AlarmSchedule.next(snoozed, fireAt, utc)!!
        assertEquals("once", next.alarmId)
        assertEquals(ms("2026-12-07T07:09:00Z"), next.atMs)
        assertTrue(next.isSnooze)

        val afterSnooze = AlarmSchedule.afterFire(snoozed, "once", next.atMs)
        assertNull(AlarmSchedule.next(afterSnooze, next.atMs, utc))
    }
}

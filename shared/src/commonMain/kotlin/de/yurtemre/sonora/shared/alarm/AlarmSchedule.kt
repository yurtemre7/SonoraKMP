package de.yurtemre.sonora.shared.alarm

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.TimeZone
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** The one alarm the system has to wake the phone for: [atMs] is an absolute epoch time. */
data class NextAlarm(val alarmId: String, val atMs: Long, val isSnooze: Boolean)

/**
 * Pure fire-time maths for the wake-up alarm (no clock, no Android): the next local wall-clock occurrence of an
 * alarm, repeat days, DST and snooze. Only one exact alarm is ever scheduled, the earliest of all [next].
 */
object AlarmSchedule {
    /** A snooze that came due while the phone was off still rings within this window after boot; older ones are dropped. */
    const val SNOOZE_GRACE_MS = 10 * 60_000L

    /** How long an alarm rings before it stops by itself (as if dismissed). */
    const val RING_TIMEOUT_MS = 15 * 60_000L

    /**
     * The first time strictly after [afterMs] at which [alarm] is due in [zone], or null when it is disabled.
     * The wall-clock time is resolved per day, so a DST change moves the instant, not the clock face: a time in the
     * spring-forward gap rings at the same offset into the gap (02:30 becomes 03:30), a time in the autumn overlap
     * rings the first time it occurs.
     */
    fun nextFire(alarm: Alarm, afterMs: Long, zone: TimeZone): Long? {
        if (!alarm.enabled) return null
        val a = alarm.normalized()
        val today = Instant.fromEpochMilliseconds(afterMs).toLocalDateTime(zone).date
        // A week plus the day after covers every repeat pattern, and a one-off needs today or tomorrow.
        for (offset in 0..8) {
            val date = today.plus(DatePeriod(days = offset))
            if (a.repeatDays != 0 && !AlarmDays.contains(a.repeatDays, date.dayOfWeek)) continue
            val at = LocalDateTime(date, LocalTime(a.hour, a.minute)).toInstant(zone).toEpochMilliseconds()
            if (at > afterMs) return at
        }
        return null
    }

    /** The earliest of all alarms' next fire times and their pending snoozes, or null when nothing is armed. */
    fun next(data: AlarmsData, nowMs: Long, zone: TimeZone): NextAlarm? {
        var best: NextAlarm? = null
        for (alarm in data.alarms) {
            if (!alarm.enabled) continue
            val candidates = listOfNotNull(
                nextFire(alarm, nowMs, zone)?.let { NextAlarm(alarm.id, it, isSnooze = false) },
                data.snoozes[alarm.id]?.takeIf { it > nowMs - SNOOZE_GRACE_MS }?.let { NextAlarm(alarm.id, it, isSnooze = true) },
            )
            for (c in candidates) {
                val b = best
                if (b == null || c.atMs < b.atMs) best = c
            }
        }
        return best
    }

    /** When a snooze started at [nowMs] ends. */
    fun snoozeUntil(nowMs: Long, snoozeMinutes: Int): Long =
        nowMs + snoozeMinutes.coerceIn(Alarm.MIN_SNOOZE_MINUTES, Alarm.MAX_SNOOZE_MINUTES) * 60_000L

    /**
     * State after alarm [id] rang (or a snooze of it did): its snooze is cleared, a one-off alarm switches itself off.
     * Stale snoozes (past the grace window) and those of deleted alarms are dropped too.
     */
    fun afterFire(data: AlarmsData, id: String, nowMs: Long): AlarmsData {
        val alarms = data.alarms.map { if (it.id == id && it.repeatDays == 0) it.copy(enabled = false) else it }
        val ids = alarms.map { it.id }.toSet()
        val snoozes = data.snoozes.filter { (k, v) -> k != id && k in ids && v > nowMs - SNOOZE_GRACE_MS }
        return data.copy(alarms = alarms, snoozes = snoozes)
    }

    /** A snooze of alarm [id] started at [nowMs]; ignored for an unknown alarm. */
    fun snooze(data: AlarmsData, id: String, nowMs: Long): AlarmsData {
        val alarm = data.alarm(id) ?: return data
        return data.copy(snoozes = data.snoozes + (id to snoozeUntil(nowMs, alarm.snoozeMinutes)))
    }
}

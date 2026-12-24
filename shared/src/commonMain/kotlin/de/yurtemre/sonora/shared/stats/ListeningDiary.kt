package de.yurtemre.sonora.shared.stats

import de.yurtemre.sonora.shared.repo.api.PlayEventRecord
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * Listening diary maths. Pure: every function takes the [TimeZone] it buckets days in, so DST changes and
 * travelling are testable. A play belongs to the local day it *started* on.
 */
object ListeningDiary {
    fun dayOf(ms: Long, zone: TimeZone): LocalDate = Instant.fromEpochMilliseconds(ms).toLocalDateTime(zone).date

    /** Half-open `[from, to)` epoch ms of [date]; 23 or 25 hours long on a DST change. */
    fun dayRangeMs(date: LocalDate, zone: TimeZone): LongRange {
        val from = date.atStartOfDayIn(zone).toEpochMilliseconds()
        val to = date.plus(DatePeriod(days = 1)).atStartOfDayIn(zone).toEpochMilliseconds()
        return from until to
    }

    /** `[from, to)` bounds suitable for DAO queries. */
    fun dayBoundsMs(date: LocalDate, zone: TimeZone): Pair<Long, Long> =
        dayRangeMs(date, zone).let { it.first to it.last + 1 }

    fun playsPerDay(startsMs: Iterable<Long>, zone: TimeZone): Map<LocalDate, Int> {
        val out = HashMap<LocalDate, Int>()
        for (ms in startsMs) out.merge(dayOf(ms, zone), 1, Int::plus)
        return out
    }

    data class Streaks(val current: Int, val longest: Int)

    /**
     * Longest run of consecutive days with plays, and the run that is still alive: it counts when it ends
     * today or yesterday (today is not over yet), otherwise the current streak is 0.
     */
    fun streaks(days: Set<LocalDate>, today: LocalDate): Streaks {
        if (days.isEmpty()) return Streaks(0, 0)
        val sorted = days.sorted()
        var longest = 1
        var run = 1
        for (i in 1 until sorted.size) {
            run = if (sorted[i - 1].daysUntil(sorted[i]) == 1) run + 1 else 1
            if (run > longest) longest = run
        }
        val current = if (sorted.last().daysUntil(today) in 0..1) run else 0
        return Streaks(current, longest)
    }

    /** One heat-grid cell; [level] 0 = no plays, 1..4 = quartile among the active days. */
    data class HeatCell(val date: LocalDate, val plays: Int, val level: Int)

    /** Columns are weeks starting on [weekStart]; each column has 7 slots, null where the slot is outside [year]. */
    data class HeatGrid(val year: Int, val weeks: List<List<HeatCell?>>, val maxPlays: Int, val activeDays: Int, val totalPlays: Int)

    fun heatGrid(playsPerDay: Map<LocalDate, Int>, year: Int, weekStart: DayOfWeek = DayOfWeek.MONDAY): HeatGrid {
        val first = LocalDate(year, 1, 1)
        val last = LocalDate(year, 12, 31)
        val counts = ArrayList<Int>()
        var d = first
        while (d <= last) {
            playsPerDay[d]?.takeIf { it > 0 }?.let(counts::add)
            d = d.plus(DatePeriod(days = 1))
        }
        val sorted = counts.sorted()
        fun levelFor(n: Int): Int {
            if (n <= 0) return 0
            // Rank among active days, so one huge day does not wash everything else out.
            val rank = sorted.indexOfLast { it <= n } + 1
            return ((rank * 4 + sorted.size - 1) / sorted.size).coerceIn(1, 4)
        }
        val offset = (first.dayOfWeek.ordinal - weekStart.ordinal + 7) % 7
        val weeks = ArrayList<List<HeatCell?>>()
        var day = first.minus(DatePeriod(days = offset))
        while (day <= last) {
            val start = day
            weeks += List(7) { i ->
                val cell = start.plus(DatePeriod(days = i))
                if (cell.year != year) null else (playsPerDay[cell] ?: 0).let { HeatCell(cell, it, levelFor(it)) }
            }
            day = day.plus(DatePeriod(days = 7))
        }
        return HeatGrid(year, weeks, sorted.lastOrNull() ?: 0, counts.size, counts.sum())
    }

    /** "On this day": [date]'s month/day in each earlier year back to [earliestYear], newest first. Feb 29 only in leap years. */
    fun onThisDayDates(date: LocalDate, earliestYear: Int): List<LocalDate> =
        (date.year - 1 downTo earliestYear).mapNotNull { y ->
            runCatching { LocalDate(y, date.month, date.day) }.getOrNull()
        }

    /**
     * The [events] that count as a play, by the rule Statistics counts with: 80 % of the song heard. The rest are songs
     * skipped or left early. A track that ran to its end says itself how long it was; for the others [durationMsOf] is
     * asked (null, a song no longer in the library, is not counted).
     */
    fun plays(events: List<PlayEventRecord>, durationMsOf: (songId: Long) -> Long?): List<PlayEventRecord> = events.filter { e ->
        val full = if (e.reason == PlayEndReason.Completed.code) e.endPositionMs else durationMsOf(e.songId) ?: 0
        full > 0 && e.playedMs + ListenSessionTracker.TOLERANCE_MS >= ListenSessionTracker.completeMilestone(full)
    }

    data class SongPlays(val songId: Long, val plays: Int)

    /** Songs by play count in [events] (ties: played earlier first), at most [n]. */
    fun topSongs(events: List<PlayEventRecord>, n: Int): List<SongPlays> {
        val counts = LinkedHashMap<Long, Int>()
        for (e in events.sortedBy { it.startedAtMs }) counts.merge(e.songId, 1, Int::plus)
        return counts.entries.sortedByDescending { it.value }.take(n).map { SongPlays(it.key, it.value) }
    }

    /** First year for the year picker: the year of the oldest event, or [thisYear]. */
    fun earliestYear(earliestMs: Long?, zone: TimeZone, thisYear: Int): Int =
        earliestMs?.let { dayOf(it, zone).year }?.coerceAtMost(thisYear) ?: thisYear
}

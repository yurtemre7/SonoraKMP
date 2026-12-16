package de.yurtemre.sonora.ui.format

import android.content.Context
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import de.yurtemre.sonora.R
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.text.NumberFormat
import java.util.Locale

/** Unit of one [CompactDurationPart]. */
enum class DurationUnit { DAYS, HOURS, MINUTES, SECONDS }

/** One value of the compact total, e.g. 7 [DurationUnit.HOURS]. */
data class CompactDurationPart(val unit: DurationUnit, val value: Int)

/** Total-duration parts per audit/data §10.2 (LIB-15). Null part = omitted. */
data class DurationParts(val days: Long?, val hours: Long?, val minutes: Long?, val seconds: Long)

object DurationFormat {
    /** Song `m:ss` (minutes unbounded, parity). */
    fun mss(totalSeconds: Long): String {
        val s = totalSeconds.coerceAtLeast(0)
        return "%d:%02d".format(Locale.ROOT, s / 60, s % 60)
    }

    /** Seek bar: `h:mm:ss` when ≥ 1 h else `m:ss` (FIX D-05). */
    fun clock(totalSeconds: Long): String {
        val s = totalSeconds.coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(Locale.ROOT, s / 3600, (s / 60) % 60, s % 60) else mss(s)
    }

    fun clockMs(ms: Long): String = clock(ms / 1000)

    /** d if > 0, h if h%24 > 0, minutes always (FIX D-60: never "1h 5s"), always s. */
    fun totalParts(totalSeconds: Long): DurationParts {
        val s = totalSeconds.coerceAtLeast(0)
        val d = s / 86400; val h = (s / 3600) % 24; val m = (s / 60) % 60
        return DurationParts(
            days = d.takeIf { it > 0 },
            hours = h.takeIf { it > 0 },
            minutes = m,
            seconds = s % 60,
        )
    }

    /**
     * The two largest units of [totalSeconds] ("1d 7h", "7h 48m", "48m 47s"; below a minute just "47s"), so the
     * library header's stats line stays short enough never to wrap. Pure; units are localized by [compactText].
     */
    fun compactParts(totalSeconds: Long): List<CompactDurationPart> {
        val s = totalSeconds.coerceAtLeast(0)
        val d = (s / 86400).toInt(); val h = ((s / 3600) % 24).toInt(); val m = ((s / 60) % 60).toInt(); val sec = (s % 60).toInt()
        return when {
            d > 0 -> listOf(CompactDurationPart(DurationUnit.DAYS, d), CompactDurationPart(DurationUnit.HOURS, h))
            h > 0 -> listOf(CompactDurationPart(DurationUnit.HOURS, h), CompactDurationPart(DurationUnit.MINUTES, m))
            m > 0 -> listOf(CompactDurationPart(DurationUnit.MINUTES, m), CompactDurationPart(DurationUnit.SECONDS, sec))
            else -> listOf(CompactDurationPart(DurationUnit.SECONDS, sec))
        }
    }

    /** Localized [compactParts] text, using the same unit resources as [totalText]. */
    fun compactText(context: Context, totalSeconds: Long): String {
        val res = context.resources
        return compactParts(totalSeconds).joinToString(res.getString(R.string.duration_part_separator)) {
            when (it.unit) {
                DurationUnit.DAYS -> res.getString(R.string.duration_part_days, it.value)
                DurationUnit.HOURS -> res.getString(R.string.duration_part_hours, it.value)
                DurationUnit.MINUTES -> res.getString(R.string.duration_part_minutes, it.value)
                DurationUnit.SECONDS -> res.getString(R.string.seconds_abbr, it.value)
            }
        }
    }

    /** Localized total text, e.g. "1d 2h 3m 4s" / "1日 2時間 3分 4秒". */
    fun totalText(context: Context, totalSeconds: Long, locale: Locale): String {
        // All units come from resources so languages never mix (e.g. ja "56分21秒", not "56m 21秒").
        val p = totalParts(totalSeconds)
        val res = context.resources
        return buildList {
            p.days?.let { add(res.getString(R.string.duration_part_days, it.toInt())) }
            p.hours?.let { add(res.getString(R.string.duration_part_hours, it.toInt())) }
            p.minutes?.let { add(res.getString(R.string.duration_part_minutes, it.toInt())) }
            add(res.getString(R.string.seconds_abbr, p.seconds.toInt()))
        }.joinToString(res.getString(R.string.duration_part_separator))
    }
}

object SizeFormat {
    /** Locale-aware file size (context locale). */
    fun fileSize(context: Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)
}

enum class RelativeDay { TODAY, YESTERDAY, THIS_WEEK, OLDER }

object DateFormats {
    private fun pattern(locale: Locale, skeleton: String) =
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)

    fun date(instant: Instant, locale: Locale, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(instant.atZone(zone))

    /** Locale short date, e.g. "11/23/26" or "2026/11/23". */
    fun shortDate(instant: Instant, locale: Locale, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale).format(instant.atZone(zone))

    fun dateTime(instant: Instant, locale: Locale, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).format(instant.atZone(zone))

    fun time(instant: Instant, locale: Locale, is24h: Boolean, zone: ZoneId = ZoneId.systemDefault()): String =
        pattern(locale, if (is24h) "Hm" else "hm").format(instant.atZone(zone))

    fun monthYear(date: LocalDate, locale: Locale): String = pattern(locale, "yMMMM").format(date)

    fun monthDay(date: LocalDate, locale: Locale): String = pattern(locale, "MMMd").format(date)

    fun weekdayName(day: DayOfWeek, locale: Locale, style: TextStyle = TextStyle.FULL): String =
        day.getDisplayName(style, locale)

    fun relativeDay(date: LocalDate, today: LocalDate): RelativeDay = when {
        date == today -> RelativeDay.TODAY
        date == today.minusDays(1) -> RelativeDay.YESTERDAY
        date.isAfter(today.minusDays(7)) && date.isBefore(today) -> RelativeDay.THIS_WEEK
        else -> RelativeDay.OLDER
    }

    /** Today / Yesterday (resources) / weekday name / localized date. */
    fun relativeDayLabel(context: Context, date: LocalDate, today: LocalDate, locale: Locale): String =
        when (relativeDay(date, today)) {
            RelativeDay.TODAY -> context.getString(R.string.today)
            RelativeDay.YESTERDAY -> context.getString(R.string.yesterday)
            RelativeDay.THIS_WEEK -> weekdayName(date.dayOfWeek, locale)
            RelativeDay.OLDER -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(date)
        }
}

/** [fraction] (0..1) as a whole-number percentage in [locale]'s style ("42%", "%42", "42 %"). */
fun percentText(fraction: Float, locale: Locale): String =
    NumberFormat.getPercentInstance(locale).apply { maximumFractionDigits = 0 }.format(fraction.toDouble())

/** Current app locale (follows AppCompat per-app locale via configuration). */
@Composable
@ReadOnlyComposable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

@Composable
fun rememberTotalDurationText(totalSeconds: Long): String =
    DurationFormat.totalText(LocalContext.current, totalSeconds, currentLocale())

@Composable
fun fileSizeText(bytes: Long): String = SizeFormat.fileSize(LocalContext.current, bytes)

@Composable
fun relativeDayText(date: LocalDate, today: LocalDate = LocalDate.now()): String =
    DateFormats.relativeDayLabel(LocalContext.current, date, today, currentLocale())

@Composable
fun timeText(instant: Instant): String =
    DateFormats.time(instant, currentLocale(), DateFormat.is24HourFormat(LocalContext.current))

object RelativeTime {
    /** "just now" (< 1 min), "N minutes ago", "N hours ago", else localized date-time (app locale). */
    fun ago(context: Context, thenMs: Long, nowMs: Long = System.currentTimeMillis(), locale: Locale = context.appLocale()): String {
        val diff = (nowMs - thenMs).coerceAtLeast(0)
        val min = diff / 60_000
        val res = context.resources
        return when {
            min < 1 -> context.getString(R.string.a11y_just_now)
            min < 60 -> res.getQuantityString(R.plurals.a11y_minutes_ago, min.toInt(), min.toInt())
            min < 24 * 60 -> (min / 60).toInt().let { res.getQuantityString(R.plurals.a11y_hours_ago, it, it) }
            else -> DateFormats.dateTime(Instant.ofEpochMilli(thenMs), locale)
        }
    }
}

@Composable
fun relativeTimeText(thenMs: Long): String =
    RelativeTime.ago(LocalContext.current, thenMs, System.currentTimeMillis(), currentLocale())

/** Time left until a refresh, broken down for display; every part is zero or more. */
data class CountdownParts(val days: Long, val hours: Long, val minutes: Long)

/** Floors to whole minutes; a negative [remainingMs] counts as zero. */
fun formatCountdown(remainingMs: Long): CountdownParts {
    val minutesTotal = remainingMs.coerceAtLeast(0) / 60_000
    return CountdownParts(days = minutesTotal / 1440, hours = (minutesTotal / 60) % 24, minutes = minutesTotal % 60)
}

/** "Refreshes in 3 d 4 h" / "... 5 h 10 min" / "... 42 min", all units from resources. */
fun countdownText(context: Context, parts: CountdownParts): String {
    val res = context.resources
    if (parts == CountdownParts(0, 0, 0)) {
        return res.getString(R.string.weekly_mix_refreshes_in, res.getString(R.string.weekly_mix_less_than_minute))
    }
    val sep = res.getString(R.string.duration_part_separator)
    val time = when {
        parts.days > 0 -> listOf(
            res.getString(R.string.weekly_mix_unit_days, parts.days.toInt()),
            res.getString(R.string.weekly_mix_unit_hours, parts.hours.toInt()),
        )
        parts.hours > 0 -> listOf(
            res.getString(R.string.weekly_mix_unit_hours, parts.hours.toInt()),
            res.getString(R.string.weekly_mix_unit_minutes, parts.minutes.toInt()),
        )
        else -> listOf(res.getString(R.string.weekly_mix_unit_minutes, parts.minutes.toInt()))
    }.joinToString(sep)
    return res.getString(R.string.weekly_mix_refreshes_in, time)
}

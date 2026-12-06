package de.yurtemre.sonora.alarm

import android.content.Context
import android.text.format.DateFormat
import de.yurtemre.sonora.ui.format.appLocale
import java.text.SimpleDateFormat
import java.time.format.TextStyle
import java.util.Calendar
import java.util.Locale

/** Clock and weekday text for the alarm UI, in the app language and the system 12 or 24 hour setting. */
object AlarmFormat {
    fun time(context: Context, hour: Int, minute: Int): String {
        val locale = context.appLocale()
        val pattern = DateFormat.getBestDateTimePattern(locale, if (DateFormat.is24HourFormat(context)) "Hm" else "hm")
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
        }
        return SimpleDateFormat(pattern, locale).format(cal.time)
    }

    /** Short weekday name; [isoDay] is 1 (Monday) to 7 (Sunday). */
    fun shortDay(locale: Locale, isoDay: Int): String =
        java.time.DayOfWeek.of(isoDay.coerceIn(1, 7)).getDisplayName(TextStyle.SHORT, locale)
}

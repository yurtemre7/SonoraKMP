package de.yurtemre.sonora.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import de.yurtemre.sonora.MainActivity
import de.yurtemre.sonora.diagnostics.DiagnosticsLog
import de.yurtemre.sonora.shared.alarm.AlarmSchedule
import de.yurtemre.sonora.shared.alarm.NextAlarm
import kotlinx.datetime.TimeZone

/**
 * Keeps exactly one system alarm armed: the earliest of all alarms and snoozes ([AlarmSchedule.next]).
 * [AlarmManager.setAlarmClock] wakes the phone from Doze and shows the next alarm in the system UI. From Android 12 it
 * needs an exact-alarm permission: USE_EXACT_ALARM (Android 13+) can't be taken away; on Android 12 the user can. Call [reschedule] after every change, after a fire, after boot and after a time or zone change.
 */
class AlarmScheduler(
    context: Context,
    private val store: AlarmStore,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val app = context.applicationContext

    /** Re-arms the system alarm from the stored alarms; returns what was armed (null = nothing, any old one cancelled). */
    fun reschedule(): NextAlarm? {
        val next = AlarmSchedule.next(store.snapshot(), nowMs(), TimeZone.currentSystemDefault())
        val manager = app.getSystemService(AlarmManager::class.java) ?: return next
        if (next == null) {
            cancelSystemAlarm(app)
            return null
        }
        val show = PendingIntent.getActivity(
            app, REQUEST_SHOW,
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val fire = firePendingIntent(app, next.alarmId, PendingIntent.FLAG_UPDATE_CURRENT)!!
        try {
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(next.atMs, show), fire)
        } catch (e: SecurityException) {
            // Android 12 with "Alarms & reminders" switched off: late and only as a notification, but not lost.
            DiagnosticsLog.error("Alarm", "Exact alarms are not allowed", e)
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.atMs, fire)
        }
        return next
    }

    companion object {
        private const val REQUEST_FIRE = 7101
        private const val REQUEST_SHOW = 7102

        /** The broadcast the system sends when the alarm is due. Extras do not take part in matching, so one is ever pending. */
        private fun firePendingIntent(context: Context, alarmId: String, flag: Int): PendingIntent? =
            PendingIntent.getBroadcast(
                context, REQUEST_FIRE,
                Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_FIRE).putExtra(AlarmReceiver.EXTRA_ALARM_ID, alarmId),
                flag or PendingIntent.FLAG_IMMUTABLE,
            )

        /** Cancels the armed system alarm, if any (nothing to arm, or all data wiped). */
        fun cancelSystemAlarm(context: Context) {
            val app = context.applicationContext
            val manager = app.getSystemService(AlarmManager::class.java) ?: return
            val pending = firePendingIntent(app, "", PendingIntent.FLAG_NO_CREATE) ?: return
            manager.cancel(pending)
            pending.cancel()
        }

        /** Full wipe (Settings › Privacy and data): no alarm file, no armed alarm. */
        fun wipe(context: Context) {
            cancelSystemAlarm(context)
            runCatching { AlarmStore.fileIn(context).delete() }
        }
    }
}

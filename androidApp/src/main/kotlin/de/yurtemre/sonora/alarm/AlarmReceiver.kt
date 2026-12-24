package de.yurtemre.sonora.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.yurtemre.sonora.shared.alarm.AlarmSchedule
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Entry point of the wake-up alarm: the system's alarm-clock broadcast ([ACTION_FIRE]), and the events after which the
 * one armed alarm must be computed again (boot, app update, clock or time zone change,
 * exact alarms allowed again).
 */
class AlarmReceiver : BroadcastReceiver(), KoinComponent {
    private val store: AlarmStore by inject()
    private val scheduler: AlarmScheduler by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        when (intent.action) {
            ACTION_FIRE -> {
                val id = intent.getStringExtra(EXTRA_ALARM_ID) ?: return
                // Bookkeeping first, so the next alarm is armed even if starting the sound fails: a one-off alarm
                // switches itself off, a repeating one and the other alarms are armed again.
                store.update { AlarmSchedule.afterFire(it, id, System.currentTimeMillis()) }
                scheduler.reschedule()
                AlarmService.ring(app, id)
            }
            AlarmService.ACTION_SNOOZE,
            AlarmService.ACTION_DISMISS,
            -> {
                val action = intent.action ?: return
                val snooze = action == AlarmService.ACTION_SNOOZE
                AlarmNotifier(app).cancel()
                val ringing = AlarmRingState.ringing.value
                if (ringing != null) {
                    val forwarded = runCatching {
                        app.startService(Intent(app, AlarmService::class.java).setAction(action))
                    }.isSuccess
                    if (!forwarded) {
                        val id = intent.getStringExtra(EXTRA_ALARM_ID) ?: ringing.alarmId
                        if (snooze) store.update { AlarmSchedule.snooze(it, id, System.currentTimeMillis()) }
                        scheduler.reschedule()
                        AlarmRingState.ringing.value = null
                        runCatching { app.stopService(Intent(app, AlarmService::class.java)) }
                    }
                } else {
                    val id = intent.getStringExtra(EXTRA_ALARM_ID)
                    if (snooze && id != null) {
                        store.update { AlarmSchedule.snooze(it, id, System.currentTimeMillis()) }
                    }
                    scheduler.reschedule()
                }
            }
            ACTION_SWIPED_AWAY -> {
                val ringing = AlarmRingState.ringing.value ?: return
                store.snapshot().alarm(ringing.alarmId)?.let { AlarmNotifier(app).notifyOnly(it) }
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            ACTION_EXACT_ALARMS_ALLOWED,
            -> scheduler.reschedule()
        }
    }

    companion object {
        const val ACTION_FIRE = "de.yurtemre.sonora.action.ALARM_FIRE"
        /** The notification of a ringing alarm was swiped away. */
        const val ACTION_SWIPED_AWAY = "de.yurtemre.sonora.action.ALARM_SWIPED_AWAY"
        const val EXTRA_ALARM_ID = "alarm_id"

        /** AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED (API 31): sent when the user allows them again. */
        private const val ACTION_EXACT_ALARMS_ALLOWED = "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
    }
}

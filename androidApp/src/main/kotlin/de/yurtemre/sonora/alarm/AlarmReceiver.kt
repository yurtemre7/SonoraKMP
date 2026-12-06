package de.yurtemre.sonora.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.yurtemre.sonora.shared.alarm.AlarmSchedule
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Entry point of the wake-up alarm: the system's alarm-clock broadcast ([ACTION_FIRE]), and the events after which the
 * one armed alarm must be computed again (boot, app update, clock or time zone change).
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
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            -> scheduler.reschedule()
        }
    }

    companion object {
        const val ACTION_FIRE = "de.yurtemre.sonora.action.ALARM_FIRE"
        const val EXTRA_ALARM_ID = "alarm_id"
    }
}

package de.yurtemre.sonora.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.alarm.Alarm
import de.yurtemre.sonora.ui.format.withAppLocale

/**
 * The notification of a ringing alarm: high importance (heads-up), alarm category, Snooze and Dismiss. It carries a
 * full-screen intent to [AlarmRingActivity] only while the system allows it; otherwise it stays a heads-up.
 */
class AlarmNotifier(private val context: Context) {
    fun build(alarm: Alarm): Notification {
        ensureChannel()
        val localized = context.withAppLocale()
        val screen = PendingIntent.getActivity(
            context, REQUEST_SCREEN,
            Intent(context, AlarmRingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(alarm.label.ifBlank { localized.getString(R.string.alarm_notification_title) })
            .setContentText(AlarmFormat.time(context, alarm.hour, alarm.minute))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(screen)
            // From Android 14 on it can be swiped away while the alarm rings on: then it comes back.
            .setDeleteIntent(receiverPi(AlarmReceiver.ACTION_SWIPED_AWAY, REQUEST_SWIPED_AWAY, alarm.id))
            .addAction(0, localized.getString(R.string.alarm_action_snooze), receiverPi(AlarmService.ACTION_SNOOZE, REQUEST_SNOOZE, alarm.id))
            .addAction(0, localized.getString(R.string.alarm_action_dismiss), receiverPi(AlarmService.ACTION_DISMISS, REQUEST_DISMISS, alarm.id))
        if (AlarmPermissions.fullScreenAllowed(context)) builder.setFullScreenIntent(screen, true)
        return builder.build()
    }

    /** Posts the notification on its own (the foreground service could not start); a no-op without the permission. */
    fun notifyOnly(alarm: Alarm) {
        if (!AlarmPermissions.notificationsGranted(context)) return
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, build(alarm))
        } catch (_: SecurityException) {
        }
    }

    fun cancel() = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.withAppLocale().getString(R.string.alarm_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.withAppLocale().getString(R.string.alarm_channel_description)
                // The alarm plays its own sound through the player; the notification itself stays silent.
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
    }

    private fun receiverPi(action: String, requestCode: Int, alarmId: String): PendingIntent =
        PendingIntent.getBroadcast(
            context, requestCode,
            Intent(context, AlarmReceiver::class.java)
                .setAction(action)
                .putExtra(AlarmReceiver.EXTRA_ALARM_ID, alarmId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    companion object {
        const val CHANNEL_ID = "wakeup_alarm"
        const val NOTIFICATION_ID = 8895
        private const val REQUEST_SCREEN = 7201
        private const val REQUEST_SNOOZE = 7202
        private const val REQUEST_DISMISS = 7203
        private const val REQUEST_SWIPED_AWAY = 7204
    }
}

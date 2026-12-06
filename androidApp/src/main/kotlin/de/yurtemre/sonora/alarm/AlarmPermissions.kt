package de.yurtemre.sonora.alarm

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import de.yurtemre.sonora.permissions.MediaPermissions

/**
 * What the ringing alarm needs beyond the alarm itself. The alarm rings without either: notifications (API 33+) show
 * Snooze and Dismiss, and the full-screen intent (API 34+ needs the user's OK in system settings) opens it over the
 * lock screen. Both are asked for with an in-app rationale first.
 */
object AlarmPermissions {
    fun notificationsGranted(context: Context): Boolean = MediaPermissions.hasNotifications(context)

    /** Below API 34 the manifest permission is granted at install. */
    fun fullScreenAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == true

    /** Whether the system has a separate screen to grant it (API 34+). */
    val fullScreenNeedsSettings: Boolean get() = Build.VERSION.SDK_INT >= 34

    /** The system screen where the user allows full-screen notifications for this app (API 34+). */
    fun fullScreenSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= 34) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.fromParts("package", context.packageName, null))
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        }
}

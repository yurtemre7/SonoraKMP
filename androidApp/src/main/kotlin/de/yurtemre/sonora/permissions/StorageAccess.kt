package de.yurtemre.sonora.permissions

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import de.yurtemre.sonora.platform.WriteAccess

/**
 * Write access to the music folders for the folder file actions (rename, delete to the app trash) and, since D-121,
 * the main route of the tag editors. Android 11+ needs
 * "All files access" (MANAGE_EXTERNAL_STORAGE, granted on a system settings page, never a dialog); API 24 to 29 uses
 * WRITE_EXTERNAL_STORAGE. Reading the library needs neither (see [MediaPermissions]).
 */
object StorageAccess {
    /** True when the grant is given on a system settings page ("All files access"), false for a runtime dialog. */
    val needsSettingsPage: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun hasAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) WriteAccess.allFilesGranted()
        else ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /**
     * Restarts the app (D-121 "Restart to apply"): some builds only apply a fresh All files grant to a new process.
     * Relaunches the start activity in a new task, then ends this process.
     */
    fun restartApp(context: Context) {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        var c: Context? = context
        while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
        (c as? android.app.Activity)?.finishAffinity()
        context.startActivity(launch)
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /**
     * Opens the "All files access" page of this app (the general list when the device has no per-app page). Call on
     * Android 11+ only, after the in-app rationale. The user may come back without granting: check [hasAccess] on
     * resume.
     */
    fun openAllFilesSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val app = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", context.packageName, null))
        val general = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        for (intent in listOf(app, general)) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (_: ActivityNotFoundException) {
                // try the next page
            } catch (_: SecurityException) {
            }
        }
        return false
    }
}

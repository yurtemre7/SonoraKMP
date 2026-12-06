package de.yurtemre.sonora.permissions

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Write access to the music folders for the folder file actions (rename, delete to the app trash). Android 11+ needs
 * "All files access" (MANAGE_EXTERNAL_STORAGE, granted on a system settings page, never a dialog); API 24 to 29 uses
 * WRITE_EXTERNAL_STORAGE. Reading the library needs neither (see [MediaPermissions]).
 */
object StorageAccess {
    /** True when the grant is given on a system settings page ("All files access"), false for a runtime dialog. */
    val needsSettingsPage: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun hasAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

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

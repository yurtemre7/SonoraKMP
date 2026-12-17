package de.yurtemre.sonora.theme

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import de.yurtemre.sonora.shared.model.ThemeModeSetting

/**
 * Makes the window, splash and every system-styled surface (dialogs, bottom sheets, the alarm screen) follow the
 * Appearance setting, not the phone's night mode (D-115).
 *
 * The setting lives in DataStore, which is asynchronous, but AppCompat needs the night mode before the first activity
 * creates its window. So the mode is mirrored into a tiny SharedPreferences file whenever it changes and read back
 * synchronously in `Application.onCreate`. DataStore stays the source of truth: the collector in the application
 * rewrites the mirror (and re-applies the mode) as soon as DataStore emits, so a stale or missing mirror (first run,
 * restored backup, cleared data) costs at most one correction; with no mirror the app follows the system.
 */
object NightModeSync {
    private const val FILE = "night_mode_mirror"
    private const val KEY = "theme_mode"

    /** The AppCompat night mode for a setting: Light = NO, Dark = YES, System = follow the system. */
    fun toNightMode(mode: ThemeModeSetting): Int = when (mode) {
        ThemeModeSetting.Light -> AppCompatDelegate.MODE_NIGHT_NO
        ThemeModeSetting.Dark -> AppCompatDelegate.MODE_NIGHT_YES
        ThemeModeSetting.System -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
    }

    /** Writes the mirror (asynchronously committed; the in-memory value is visible to readers at once). */
    fun write(context: Context, mode: ThemeModeSetting) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, mode.storageName).apply()
    }

    /** Reads the mirror; [ThemeModeSetting.System] when none was written or the value is unknown. */
    fun read(context: Context): ThemeModeSetting =
        ThemeModeSetting.fromStorage(context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null))

    /** The platform per-app night mode (API 31+) for a setting. */
    fun toUiModeNight(mode: ThemeModeSetting): Int = when (mode) {
        ThemeModeSetting.Light -> UiModeManager.MODE_NIGHT_NO
        ThemeModeSetting.Dark -> UiModeManager.MODE_NIGHT_YES
        ThemeModeSetting.System -> UiModeManager.MODE_NIGHT_AUTO
    }

    /**
     * Applies [mode] to AppCompat (activities recreate only when the resolved night mode actually changes) and, on
     * API 31+, to the platform per-app night mode, which the system persists and uses for the next cold-start splash
     * (the system draws it before our process starts).
     */
    fun apply(context: Context, mode: ThemeModeSetting) {
        val night = toNightMode(mode)
        if (AppCompatDelegate.getDefaultNightMode() != night) AppCompatDelegate.setDefaultNightMode(night)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(toUiModeNight(mode))
            }
        }
    }

    /** Called first thing in `Application.onCreate`, before any activity exists. */
    fun applyFromMirror(context: Context) = apply(context, read(context))
}

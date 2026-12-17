package de.yurtemre.sonora.theme

import android.content.Context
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

    /** Applies [mode] to AppCompat; activities recreate only when the resolved night mode actually changes. */
    fun apply(mode: ThemeModeSetting) {
        val night = toNightMode(mode)
        if (AppCompatDelegate.getDefaultNightMode() != night) AppCompatDelegate.setDefaultNightMode(night)
    }

    /** Called first thing in `Application.onCreate`, before any activity exists. */
    fun applyFromMirror(context: Context) = apply(read(context))
}

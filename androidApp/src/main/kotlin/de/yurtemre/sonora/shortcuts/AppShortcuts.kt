package de.yurtemre.sonora.shortcuts

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import de.yurtemre.sonora.MainActivity
import de.yurtemre.sonora.ui.format.withAppLocale

/**
 * The app shortcuts. Published from code, not from `shortcuts.xml`: those always restart the app's task (the open
 * screen would be lost), name a fixed package (the dev build has another one) and ignore the in-app language.
 */
object AppShortcuts {
    private const val TAG = "AppShortcuts"

    /** Cheap enough for every start, which also covers app updates and a changed language. */
    fun publish(context: Context) {
        val app = context.applicationContext
        val localized = app.withAppLocale()
        val shortcuts = LaunchAction.entries.mapIndexed { rank, action ->
            ShortcutInfoCompat.Builder(app, action.action)
                .setShortLabel(localized.getString(action.label))
                .setLongLabel(localized.getString(action.longLabel))
                .setIcon(IconCompat.createWithResource(app, action.icon))
                .setIntent(
                    Intent(app, MainActivity::class.java).setAction(action.action)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
                .setRank(rank)
                .build()
        }
        // Launchers may refuse (rate limit, locked user): the old ones stay.
        runCatching { ShortcutManagerCompat.setDynamicShortcuts(app, shortcuts) }
            .onFailure { Log.w(TAG, "Shortcuts not published", it) }
    }
}

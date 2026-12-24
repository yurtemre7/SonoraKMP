package de.yurtemre.sonora.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.format.withAppLocale

/** "Quick start" widget (WID-07): Shuffle all, Favorites and the weekly mix, each playing with one tap. */
class QuickStartWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) =
        appWidgetIds.forEach { render(context, appWidgetManager, it) }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) =
        render(context, appWidgetManager, appWidgetId)

    companion object {
        // Below these the labels would be cut off: icons only (their descriptions stay for TalkBack).
        private const val LABEL_MIN_WIDTH_DP = 280
        private const val LABEL_MIN_HEIGHT_DP = 56

        /** Draws every instance again (changed app language). */
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            manager.getAppWidgetIds(ComponentName(context, QuickStartWidgetProvider::class.java)).forEach { render(context, manager, it) }
        }

        private fun render(context: Context, manager: AppWidgetManager, id: Int) {
            val localized = context.withAppLocale()
            val options = manager.getAppWidgetOptions(id)
            val labels = options.dp(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) >= LABEL_MIN_WIDTH_DP &&
                options.dp(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) >= LABEL_MIN_HEIGHT_DP
            val views = RemoteViews(context.packageName, R.layout.widget_quick_start)
            fun button(button: Int, label: Int, text: Int, start: QuickStart) {
                views.setTextViewText(label, localized.getString(text))
                views.setContentDescription(button, localized.getString(text))
                views.setViewVisibility(label, if (labels) View.VISIBLE else View.GONE)
                views.setOnClickPendingIntent(button, start.pendingIntent(context))
            }
            button(R.id.quick_shuffle, R.id.quick_shuffle_label, R.string.home_card_shuffle_all, QuickStart.ShuffleAll)
            button(R.id.quick_favorites, R.id.quick_favorites_label, R.string.fav_title, QuickStart.Favorites)
            button(R.id.quick_weekly, R.id.quick_weekly_label, R.string.weekly_mix_title, QuickStart.WeeklyMix)
            manager.updateAppWidget(id, views)
        }
    }
}

/** A size the launcher reported, or "large enough" while it reports none. */
internal fun Bundle?.dp(key: String): Int = this?.getInt(key, 0)?.takeIf { it > 0 } ?: Int.MAX_VALUE

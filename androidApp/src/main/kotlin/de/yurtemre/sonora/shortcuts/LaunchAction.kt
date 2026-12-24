package de.yurtemre.sonora.shortcuts

import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import de.yurtemre.sonora.R

/** What an app shortcut (long press on the app icon) opens, in the order the launcher lists them. */
enum class LaunchAction(
    /** Intent action and shortcut id; pinned shortcuts keep it, so never rename one. */
    val action: String,
    @param:StringRes val label: Int,
    @param:StringRes val longLabel: Int,
    @param:DrawableRes val icon: Int,
) {
    ShuffleAll("de.yurtemre.sonora.shortcut.SHUFFLE_ALL", R.string.home_card_shuffle_all, R.string.home_card_shuffle_all, R.drawable.ic_shortcut_shuffle),
    Search("de.yurtemre.sonora.shortcut.SEARCH", R.string.shortcut_search, R.string.shortcut_search_long, R.drawable.ic_shortcut_search),
    Favorites("de.yurtemre.sonora.shortcut.FAVORITES", R.string.fav_title, R.string.fav_title, R.drawable.ic_shortcut_favorite),
    DrivingMode("de.yurtemre.sonora.shortcut.DRIVING_MODE", R.string.driving_mode_title, R.string.driving_mode_title, R.drawable.ic_shortcut_driving),
    ;

    companion object {
        /** The shortcut [intent] came from; null for a normal start and when Recents only repeats an old one. */
        fun from(intent: Intent?): LaunchAction? {
            if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
            return entries.firstOrNull { it.action == intent.action }
        }
    }
}

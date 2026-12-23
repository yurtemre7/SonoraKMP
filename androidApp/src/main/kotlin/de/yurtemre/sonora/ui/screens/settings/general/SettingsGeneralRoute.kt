package de.yurtemre.sonora.ui.screens.settings.general

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.SwipeLeft
import androidx.compose.material.icons.rounded.SwipeRight
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.locale.AppLocales
import de.yurtemre.sonora.shared.jam.apply
import de.yurtemre.sonora.shared.model.AppLocale
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.NotificationAction
import de.yurtemre.sonora.shared.model.SongSwipeAction
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.navigation.SettingsHomeLayout
import de.yurtemre.sonora.ui.screens.settings.ChoiceRow
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** General: app language (L10N-03), where the app opens, the Home layout, and what swipes and the notification button do. */
@Composable
fun SettingsGeneralRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val repo: SettingsRepository = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()

    SettingsScaffold(stringResource(R.string.settings_section_general), onBack) {
        settingsGroup("language") {
            row("app_language") {
                ChoiceRow(
                    title = stringResource(R.string.settings_language_title),
                    options = AppLocale.entries,
                    selected = s.appLocale,
                    label = { languageLabel(it) },
                    onSelect = { locale ->
                        scope.launch {
                            repo.setAppLocale(locale)
                            AppLocales.apply(locale)
                        }
                    },
                    icon = Icons.Rounded.Language,
                )
            }
        }
        settingsGroup("startup", { stringResource(R.string.settings_section_startup) }) {
            row("start_page") {
                ChoiceRow(
                    title = stringResource(R.string.settings_start_page),
                    options = listOf(-1, 0, 1, 2, 3),
                    selected = if (s.startOnHome) -1 else s.defaultStartPage,
                    label = { startPageLabel(it) },
                    onSelect = { scope.launch { repo.setStartView(it == -1, it.coerceAtLeast(0)) } },
                    icon = Icons.Rounded.Home,
                    subtitle = stringResource(R.string.settings_start_page_subtitle),
                )
            }
            row("home_layout") {
                SettingsRow(
                    stringResource(R.string.home_layout_title), icon = Icons.Rounded.ViewAgenda,
                    subtitle = stringResource(R.string.home_layout_row_subtitle), chevron = true,
                    onClick = { onNavigate(SettingsHomeLayout) },
                )
            }
        }
        settingsGroup("swipes", { stringResource(R.string.settings_section_swipes) }) {
            row("swipe_right") {
                ChoiceRow(
                    title = stringResource(R.string.settings_swipe_right),
                    options = SongSwipeAction.entries,
                    selected = s.swipeRightAction,
                    label = { swipeActionLabel(it) },
                    onSelect = { scope.launch { repo.setSwipeRightAction(it) } },
                    icon = Icons.Rounded.SwipeRight,
                )
            }
            row("swipe_left") {
                ChoiceRow(
                    title = stringResource(R.string.settings_swipe_left),
                    options = SongSwipeAction.entries,
                    selected = s.swipeLeftAction,
                    label = { swipeActionLabel(it) },
                    onSelect = { scope.launch { repo.setSwipeLeftAction(it) } },
                    icon = Icons.Rounded.SwipeLeft,
                )
            }
        }
        settingsGroup("notification", { stringResource(R.string.settings_section_notification) }) {
            row("notification_action") {
                ChoiceRow(
                    title = stringResource(R.string.settings_notification_action_title),
                    options = NotificationAction.entries,
                    selected = s.notificationAction,
                    label = { notificationActionLabel(it) },
                    onSelect = { scope.launch { repo.setNotificationAction(it) } },
                    icon = Icons.Rounded.Notifications,
                    subtitle = stringResource(R.string.settings_notification_action_subtitle),
                )
            }
        }
    }
}

/** Language names are shown in their own language (L10N-03); "Follow system" follows the UI language. */
@Composable
private fun languageLabel(locale: AppLocale): String = stringResource(
    when (locale) {
        AppLocale.System -> R.string.language_system
        AppLocale.English -> R.string.settings_language_english
        AppLocale.Japanese -> R.string.settings_language_japanese
        AppLocale.Turkish -> R.string.settings_language_turkish
    },
)

@Composable
private fun swipeActionLabel(action: SongSwipeAction): String = stringResource(
    when (action) {
        SongSwipeAction.PlayNext -> R.string.settings_swipe_action_play_next
        SongSwipeAction.AddToQueue -> R.string.settings_swipe_action_add_to_queue
        SongSwipeAction.ToggleFavorite -> R.string.settings_swipe_action_favorite
        SongSwipeAction.Off -> R.string.settings_swipe_action_off
    },
)

@Composable
private fun notificationActionLabel(action: NotificationAction): String = stringResource(
    when (action) {
        NotificationAction.Close -> R.string.settings_notification_action_close
        NotificationAction.Favorite -> R.string.settings_notification_action_favorite
        NotificationAction.Repeat -> R.string.settings_notification_action_repeat
        NotificationAction.Shuffle -> R.string.settings_notification_action_shuffle
        NotificationAction.None -> R.string.settings_notification_action_none
    },
)

/** -1 is Home, 0..3 the library tabs. */
@Composable
private fun startPageLabel(option: Int): String =
    stringResource(if (option == -1) R.string.settings_tab_home else StartPageLabels.getOrElse(option) { StartPageLabels[0] })

private val StartPageLabels = listOf(
    R.string.settings_tab_songs, R.string.settings_tab_albums, R.string.settings_tab_artists, R.string.settings_tab_playlists,
)

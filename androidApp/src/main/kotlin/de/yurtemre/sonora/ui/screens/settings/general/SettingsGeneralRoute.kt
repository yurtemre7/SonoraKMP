package de.yurtemre.sonora.ui.screens.settings.general

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.SwipeLeft
import androidx.compose.material.icons.rounded.SwipeRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.locale.AppLocales
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.SongSwipeAction
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.screens.settings.ChoiceRow
import de.yurtemre.sonora.ui.screens.settings.LanguageDialog
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.languageLabel
import de.yurtemre.sonora.ui.screens.settings.settingsHeader
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** General page of the settings hub: app language (L10N-03), start page, and song-row swipe actions. */
@Composable
fun SettingsGeneralRoute(onBack: () -> Unit) {
    val repo: SettingsRepository = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var showLanguage by remember { mutableStateOf(false) }

    SettingsScaffold(stringResource(R.string.settings_section_general), onBack) {
        item(key = "language") {
            SettingsRow(
                title = stringResource(R.string.settings_language_title),
                subtitle = languageLabel(s.appLocale),
                icon = Icons.Rounded.Language,
                onClick = { showLanguage = true },
            )
        }
        settingsHeader("startup") { stringResource(R.string.settings_section_startup) }
        item(key = "start_page") {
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
        settingsHeader("swipes") { stringResource(R.string.settings_section_swipes) }
        item(key = "swipe_right") {
            ChoiceRow(
                title = stringResource(R.string.settings_swipe_right),
                options = SongSwipeAction.entries,
                selected = s.swipeRightAction,
                label = { swipeActionLabel(it) },
                onSelect = { scope.launch { repo.setSwipeRightAction(it) } },
                icon = Icons.Rounded.SwipeRight,
            )
        }
        item(key = "swipe_left") {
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

    if (showLanguage) {
        LanguageDialog(
            current = s.appLocale,
            onSelect = { locale ->
                showLanguage = false
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                scope.launch {
                    repo.setAppLocale(locale)
                    AppLocales.apply(locale)
                }
            },
            onDismiss = { showLanguage = false },
        )
    }
}

@Composable
private fun swipeActionLabel(action: SongSwipeAction): String = stringResource(
    when (action) {
        SongSwipeAction.PlayNext -> R.string.settings_swipe_action_play_next
        SongSwipeAction.AddToQueue -> R.string.settings_swipe_action_add_to_queue
        SongSwipeAction.ToggleFavorite -> R.string.settings_swipe_action_favorite
        SongSwipeAction.Off -> R.string.settings_swipe_action_off
    },
)

/** Label of the start view in [settings]: Home, or the library tab it opens on. */
@Composable
fun startPageLabel(settings: AppSettings): String = startPageLabel(if (settings.startOnHome) -1 else settings.defaultStartPage)

/** -1 is Home, 0..3 the library tabs. */
@Composable
private fun startPageLabel(option: Int): String =
    stringResource(if (option == -1) R.string.settings_tab_home else StartPageLabels.getOrElse(option) { StartPageLabels[0] })

private val StartPageLabels = listOf(
    R.string.settings_tab_songs, R.string.settings_tab_albums, R.string.settings_tab_artists, R.string.settings_tab_playlists,
)

package de.yurtemre.sonora.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.BuildConfig
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.navigation.DebugCaches
import de.yurtemre.sonora.ui.navigation.SettingsAppearance
import de.yurtemre.sonora.ui.navigation.SettingsConnect
import de.yurtemre.sonora.ui.navigation.SettingsData
import de.yurtemre.sonora.ui.navigation.SettingsGeneral
import de.yurtemre.sonora.ui.navigation.SettingsInfo
import de.yurtemre.sonora.ui.navigation.SettingsLibrary
import de.yurtemre.sonora.ui.navigation.SettingsOnline
import de.yurtemre.sonora.ui.navigation.SettingsPlayback
import de.yurtemre.sonora.ui.navigation.SettingsUpdates
import de.yurtemre.sonora.ui.screens.settings.general.startPageLabel
import de.yurtemre.sonora.ui.screens.settings.online.enabledOnlineExtras
import org.koin.compose.koinInject

/**
 * Settings hub (SET-01, L10N-03): one row per focused sub page, grouped as Music (library, playback, connect),
 * App (appearance, general, privacy and data) and About (updates, info; developer tools in debug builds).
 * Rows whose page holds a few values show a live summary. [onNavigate] pushes a destination; [onOpenUpdates] opens
 * the update/channel screen (P5-22), else the Updates page is pushed.
 */
@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    onNavigate: (NavKey) -> Unit = {},
    onOpenUpdates: (() -> Unit)? = null,
) {
    val settingsRepository: SettingsRepository = koinInject()
    val libraryRepository: LibraryRepository = koinInject()
    val settings by settingsRepository.settings.collectAsStateWithLifecycle(AppSettings())
    val songs by libraryRepository.songs.collectAsStateWithLifecycle(emptyList())

    SettingsScaffold(stringResource(R.string.nav_title_settings), onBack) {
        settingsHeader("music") { stringResource(R.string.settings_hub_section_music) }
        item(key = "library") {
            SettingsRow(
                stringResource(R.string.settings_section_library), icon = Icons.Rounded.LibraryMusic,
                subtitle = if (settings.scanFolderPath == null) stringResource(R.string.settings_library_no_folder)
                else pluralStringResource(R.plurals.settings_library_song_count, songs.size, songs.size),
                chevron = true,
                onClick = { onNavigate(SettingsLibrary) },
            )
        }
        item(key = "playback") {
            SettingsRow(
                stringResource(R.string.playback), icon = Icons.Outlined.PlayCircle,
                subtitle = stringResource(R.string.settings_playback_subtitle), chevron = true,
                onClick = { onNavigate(SettingsPlayback) },
            )
        }
        item(key = "connect") {
            SettingsRow(
                stringResource(R.string.settings_hub_connect_title), icon = Icons.Rounded.Devices,
                subtitle = stringResource(R.string.settings_hub_connect_subtitle), chevron = true,
                onClick = { onNavigate(SettingsConnect) },
            )
        }
        item(key = "online") {
            SettingsRow(
                stringResource(R.string.online_title), icon = Icons.Rounded.Cloud,
                subtitle = if (!settings.onlineFeaturesEnabled) stringResource(R.string.online_hub_subtitle_off)
                else stringResource(R.string.online_hub_subtitle_on, settings.enabledOnlineExtras()),
                chevron = true, onClick = { onNavigate(SettingsOnline) },
            )
        }

        settingsHeader("app") { stringResource(R.string.settings_hub_section_app) }
        item(key = "appearance") {
            SettingsRow(
                stringResource(R.string.settings_appearance_title), icon = Icons.Outlined.Palette,
                subtitle = stringResource(R.string.settings_appearance_subtitle), chevron = true,
                onClick = { onNavigate(SettingsAppearance) },
            )
        }
        item(key = "general") {
            SettingsRow(
                stringResource(R.string.settings_section_general), icon = Icons.Rounded.Language,
                subtitle = "${languageLabel(settings.appLocale)} · ${startPageLabel(settings)}", chevron = true,
                onClick = { onNavigate(SettingsGeneral) },
            )
        }
        item(key = "data") {
            SettingsRow(
                stringResource(R.string.settings_hub_data_title), icon = Icons.Outlined.PrivacyTip,
                subtitle = stringResource(R.string.settings_hub_data_subtitle), chevron = true,
                onClick = { onNavigate(SettingsData) },
            )
        }

        settingsHeader("about") { stringResource(R.string.settings_section_about) }
        item(key = "updates") {
            SettingsRow(
                stringResource(R.string.settings_updates_title), icon = Icons.Rounded.SystemUpdate,
                subtitle = stringResource(R.string.settings_updates_subtitle), chevron = true,
                onClick = { onOpenUpdates?.invoke() ?: onNavigate(SettingsUpdates) },
            )
        }
        item(key = "info") {
            SettingsRow(
                stringResource(R.string.settings_info_title), icon = Icons.Outlined.Info,
                subtitle = stringResource(R.string.settings_hub_about_subtitle), chevron = true,
                onClick = { onNavigate(SettingsInfo) },
            )
        }
        item(key = "diagnostics") {
            val prevCrashed = de.yurtemre.sonora.diagnostics.DiagnosticsLog.previousSummary.hasCrash
            SettingsRow(
                stringResource(R.string.diagnostics_title),
                icon = Icons.Rounded.BugReport,
                subtitle = stringResource(
                    if (prevCrashed) R.string.diagnostics_settings_crashed else R.string.diagnostics_settings_subtitle,
                ),
                chevron = true,
                onClick = { onNavigate(de.yurtemre.sonora.ui.navigation.Diagnostics) },
            )
        }
        if (BuildConfig.DEBUG) {
            settingsHeader("debug") { stringResource(R.string.settings_section_developer) }
            item(key = "debug") {
                SettingsRow(
                    stringResource(R.string.settings_debug_title), icon = Icons.Rounded.BugReport,
                    subtitle = stringResource(R.string.settings_debug_subtitle), chevron = true,
                    onClick = { onNavigate(DebugCaches) },
                )
            }
        }
    }
}

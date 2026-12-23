package de.yurtemre.sonora.ui.screens.settings.info

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.navigation.Changelog
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import de.yurtemre.sonora.ui.screens.update.UpdateChannelPicker
import de.yurtemre.sonora.ui.screens.update.UpdateCheckTile
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** SET-07 / P5-22: check for updates, automatic checks, update channel and the changelog. */
@Composable
fun SettingsUpdatesRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val repo: SettingsRepository = koinInject()
    val settings by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()

    SettingsScaffold(stringResource(R.string.settings_updates_title), onBack) {
        settingsGroup("check") {
            row("update_check") { UpdateCheckTile() }
            row("auto_update") {
                SwitchRow(
                    stringResource(R.string.settings_auto_updates), settings.autoCheckUpdates,
                    { v -> scope.launch { repo.setAutoCheckUpdates(v) } }, icon = Icons.Rounded.Sync,
                    subtitle = stringResource(R.string.settings_auto_updates_subtitle),
                )
            }
        }
        settingsGroup("channel_group") {
            row("channel") { UpdateChannelPicker() }
        }
        settingsGroup("changelog_group") {
            row("changelog") {
                SettingsRow(
                    stringResource(R.string.settings_changelog), icon = Icons.Rounded.History,
                    subtitle = stringResource(R.string.settings_changelog_subtitle), chevron = true,
                    onClick = { onNavigate(Changelog) },
                )
            }
        }
    }
}

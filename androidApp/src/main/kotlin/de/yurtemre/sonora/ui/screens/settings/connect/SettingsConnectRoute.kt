package de.yurtemre.sonora.ui.screens.settings.connect

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.navigation.Jam
import de.yurtemre.sonora.ui.navigation.SettingsDeviceSync
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Connect and share: Device sync and Jam, plus the Jam settings of this phone (background discovery, speaker delay). */
@Composable
fun SettingsConnectRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val repo: SettingsRepository = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()
    fun save(block: suspend SettingsRepository.() -> Unit) { scope.launch { repo.block() } }

    SettingsScaffold(stringResource(R.string.settings_hub_connect_title), onBack) {
        settingsGroup("sharing") {
            row("device_sync") {
                SettingsRow(
                    stringResource(R.string.settings_devicesync_title), icon = Icons.Rounded.Devices,
                    subtitle = stringResource(R.string.settings_devicesync_subtitle), chevron = true,
                    onClick = { onNavigate(SettingsDeviceSync) },
                )
            }
            row("jam") {
                SettingsRow(
                    stringResource(R.string.jam_title), icon = Icons.Rounded.Groups,
                    subtitle = stringResource(R.string.settings_jam_subtitle), chevron = true,
                    onClick = { onNavigate(Jam()) },
                )
            }
        }
        // One switch for both Jam and Device sync (stored as jam_warm_discovery since it began with the Jam, D-99).
        settingsGroup(
            "nearby", { stringResource(R.string.settings_section_nearby) },
            note = { stringResource(R.string.settings_jam_warm_discovery_subtitle) },
        ) {
            row("jam_warm_discovery") {
                SwitchRow(
                    stringResource(R.string.settings_jam_warm_discovery), s.jamWarmDiscovery, { save { setJamWarmDiscovery(it) } },
                    icon = Icons.Rounded.WifiFind,
                )
            }
        }
        settingsGroup("jam_options", { stringResource(R.string.settings_section_jam) }) {
            row("jam_speaker_delay") {
                SpeakerDelayRow(s.jamSpeakerDelayMs) { save { setJamSpeakerDelayMs(it) } }
            }
        }
    }
}

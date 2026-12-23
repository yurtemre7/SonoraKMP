package de.yurtemre.sonora.ui.screens.settings.playback

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.HeadsetOff
import androidx.compose.material.icons.rounded.SpatialAudio
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.CrossfeedStrength
import de.yurtemre.sonora.shared.model.HeadsetAction
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.navigation.SettingsOutputProfiles
import de.yurtemre.sonora.ui.screens.settings.ChoiceRow
import de.yurtemre.sonora.ui.screens.settings.SegmentedRow
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Headphones and Bluetooth: connecting, headset buttons (SET-04f), crossfeed (SET-04c) and output profiles (SET-04d). */
@Composable
fun SettingsHeadphonesRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val repo: SettingsRepository = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()
    fun save(block: suspend SettingsRepository.() -> Unit) { scope.launch { repo.block() } }

    SettingsScaffold(stringResource(R.string.settings_section_headphones), onBack) {
        settingsGroup("connecting", { stringResource(R.string.settings_section_connecting) }) {
            row("pause_on_disconnect") {
                SwitchRow(
                    stringResource(R.string.settings_pause_on_disconnect), s.pauseOnDisconnect, { save { setPauseOnDisconnect(it) } },
                    icon = Icons.Rounded.HeadsetOff, subtitle = stringResource(R.string.settings_pause_on_disconnect_subtitle),
                )
            }
            row("resume_on_connect") {
                SwitchRow(
                    stringResource(R.string.settings_resume_on_connect), s.resumeOnConnect, { save { setResumeOnConnect(it) } },
                    icon = Icons.Rounded.Headset, subtitle = stringResource(R.string.settings_resume_on_connect_subtitle),
                )
            }
        }
        settingsGroup(
            "headset_buttons", { stringResource(R.string.settings_headset_buttons_header) },
            note = { stringResource(R.string.settings_headset_buttons_note) },
        ) {
            row("headset_double") {
                ChoiceRow(
                    title = stringResource(R.string.settings_headset_double),
                    options = HeadsetAction.entries, selected = s.headsetDoublePress,
                    label = { headsetActionLabel(it, R.string.headset_action_default_next) },
                    onSelect = { save { setHeadsetDoublePress(it) } }, icon = Icons.Rounded.TouchApp,
                )
            }
            row("headset_triple") {
                ChoiceRow(
                    title = stringResource(R.string.settings_headset_triple),
                    options = HeadsetAction.entries, selected = s.headsetTriplePress,
                    label = { headsetActionLabel(it, R.string.headset_action_default_previous) },
                    onSelect = { save { setHeadsetTriplePress(it) } }, icon = Icons.Rounded.TouchApp,
                )
            }
        }
        settingsGroup("headphone_sound", { stringResource(R.string.settings_hub_sound_title) }) {
            row("crossfeed") {
                SegmentedRow(
                    title = stringResource(R.string.crossfeed_title),
                    options = CrossfeedStrength.entries,
                    selected = s.crossfeedStrength,
                    label = { crossfeedLabel(it) },
                    onSelect = { save { setCrossfeedStrength(it) } },
                    icon = Icons.Rounded.SpatialAudio,
                    subtitle = stringResource(R.string.crossfeed_subtitle),
                )
            }
            if (s.crossfeedStrength != CrossfeedStrength.Off) row("crossfeed_headphones_only") {
                SwitchRow(
                    stringResource(R.string.crossfeed_headphones_only_title), s.crossfeedHeadphonesOnly,
                    { save { setCrossfeedHeadphonesOnly(it) } },
                    icon = Icons.Rounded.Headphones, subtitle = stringResource(R.string.crossfeed_headphones_only_subtitle),
                )
            }
            row("bt_patch") {
                SwitchRow(
                    stringResource(R.string.mfx_bluetooth_patch), s.bluetoothMfxPatch, { save { setBluetoothMfxPatch(it) } },
                    icon = Icons.Rounded.BluetoothAudio, subtitle = stringResource(R.string.mfx_bluetooth_patch_subtitle),
                )
            }
            row("output_profiles") {
                SettingsRow(
                    stringResource(R.string.output_profiles_title), icon = Icons.Rounded.Speaker,
                    subtitle = stringResource(R.string.output_profiles_subtitle), chevron = true,
                    onClick = { onNavigate(SettingsOutputProfiles) },
                )
            }
        }
    }
}

@Composable
internal fun crossfeedLabel(strength: CrossfeedStrength): String = stringResource(
    when (strength) {
        CrossfeedStrength.Off -> R.string.crossfeed_off
        CrossfeedStrength.Low -> R.string.crossfeed_low
        CrossfeedStrength.Medium -> R.string.crossfeed_medium
        CrossfeedStrength.High -> R.string.crossfeed_high
    },
)

@Composable
private fun headsetActionLabel(action: HeadsetAction, defaultRes: Int): String = stringResource(
    when (action) {
        HeadsetAction.Default -> defaultRes
        HeadsetAction.Next -> R.string.headset_action_next
        HeadsetAction.Previous -> R.string.headset_action_previous
        HeadsetAction.SeekForward -> R.string.headset_action_seek_forward
        HeadsetAction.SeekBack -> R.string.headset_action_seek_back
        HeadsetAction.Nothing -> R.string.headset_action_nothing
    },
)

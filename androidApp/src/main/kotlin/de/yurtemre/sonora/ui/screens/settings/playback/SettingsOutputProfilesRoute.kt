package de.yurtemre.sonora.ui.screens.settings.playback

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.permissions.BluetoothDetailsRationale
import de.yurtemre.sonora.permissions.detailRows
import de.yurtemre.sonora.permissions.rememberBluetoothDetails
import de.yurtemre.sonora.playback.BluetoothOutputInfo
import de.yurtemre.sonora.playback.OutputProfileController
import de.yurtemre.sonora.shared.audio.output.KnownOutput
import de.yurtemre.sonora.shared.audio.output.OutputKind
import de.yurtemre.sonora.shared.audio.output.OutputProfile
import de.yurtemre.sonora.shared.audio.output.OutputProfileRepository
import de.yurtemre.sonora.shared.audio.output.OutputProfiles
import de.yurtemre.sonora.shared.audio.output.OutputProfilesState
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.CrossfeedStrength
import de.yurtemre.sonora.shared.queue.isEmpty
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.format.currentLocale
import de.yurtemre.sonora.ui.screens.settings.ChipsRow
import de.yurtemre.sonora.ui.screens.settings.ChoiceRow
import de.yurtemre.sonora.ui.screens.settings.SegmentedRow
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import kotlin.math.abs
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

private val MaxPreampDb = OutputProfiles.MAX_PREAMP_DB.toInt()

/** null = inherit the global ReplayGain preamp. */
private val PreampOptionsDb: List<Int?> = listOf(null) + (-MaxPreampDb..MaxPreampDb).toList()
private val CapOptionsPercent = listOf(100, 90, 80, 70, 60, 50, 40)

/**
 * Settings › Headphones and Bluetooth › Output profiles (PR 3e of docs/AUDIO_DESIGN.md): every output seen so far with a
 * switch, the EQ / crossfeed / preamp / volume cap it applies, and a button that copies the current settings.
 */
@Composable
fun SettingsOutputProfilesRoute(onBack: () -> Unit) {
    val repo: OutputProfileRepository = koinInject()
    val settingsRepo: SettingsRepository = koinInject()
    val state by repo.state.collectAsStateWithLifecycle(OutputProfilesState())
    val global by settingsRepo.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()
    fun save(profile: OutputProfile) { scope.launch { repo.save(profile) } }
    val context = LocalContext.current
    val resources = LocalResources.current
    val locale = currentLocale()
    val bluetooth = rememberBluetoothDetails()
    BluetoothDetailsRationale(bluetooth)
    // Read when the details are shown (the connected outputs can change while the page is open; reopen to refresh).
    val connectedBluetooth = remember(bluetooth.shown, state.known) {
        if (bluetooth.shown) BluetoothOutputInfo.connected(context) else emptyList()
    }

    SettingsScaffold(stringResource(R.string.output_profiles_title), onBack) {
        settingsGroup("intro", note = { stringResource(R.string.output_profiles_note) }) {
            row("note") {
                SettingsRow(
                    stringResource(if (state.known.isEmpty()) R.string.output_profiles_empty else R.string.output_profiles_title),
                    icon = Icons.Rounded.Headset, subtitle = stringResource(R.string.output_profiles_subtitle),
                )
            }
        }
        state.known.forEach { output ->
            val profile = state.profileFor(output.key)
            settingsGroup("out_${output.key}") {
                row("use_${output.key}") {
                    SwitchRow(
                        outputName(output), profile?.enabled == true,
                        { on ->
                            if (profile == null) save(OutputProfiles.fromSettings(output.key, global))
                            else save(profile.copy(enabled = on))
                        },
                        icon = kindIcon(output), subtitle = kindLabel(output),
                    )
                }
                if (OutputProfileController.kindOf(output.type) == OutputKind.Bluetooth) {
                    if (!bluetooth.shown) {
                        row("bt_${output.key}") {
                            SettingsRow(
                                stringResource(R.string.bt_details_show), icon = Icons.Rounded.BluetoothAudio,
                                subtitle = stringResource(R.string.bt_details_show_subtitle),
                                onClick = { bluetooth.request() },
                            )
                        }
                    } else {
                        val info = connectedBluetooth.firstOrNull { it.type == output.type && it.name == output.name }
                        if (info == null) {
                            row("bt_${output.key}") { SettingsNote(stringResource(R.string.bt_details_not_connected), Modifier.padding(vertical = 12.dp)) }
                        } else {
                            info.detailRows(resources, locale).forEachIndexed { i, (label, value) ->
                                row("bt_${output.key}_$i") { SettingsRow(label, subtitle = value) }
                            }
                            row("bt_${output.key}_note") { SettingsNote(stringResource(R.string.bt_details_note), Modifier.padding(vertical = 12.dp)) }
                        }
                    }
                }
                if (profile != null && profile.enabled) {
                    row("eq_${output.key}") {
                        SwitchRow(
                            stringResource(R.string.output_profiles_eq_title), profile.eqEnabled,
                            { save(profile.copy(eqEnabled = it)) },
                            icon = Icons.Rounded.GraphicEq,
                        )
                    }
                    row("xfeed_${output.key}") {
                        SegmentedRow(
                            title = stringResource(R.string.crossfeed_title),
                            options = CrossfeedStrength.entries,
                            selected = profile.crossfeed,
                            label = { crossfeedLabel(it) },
                            onSelect = { save(profile.copy(crossfeed = it)) },
                            icon = Icons.Rounded.Headset,
                        )
                    }
                    row("preamp_${output.key}") {
                        ChoiceRow(
                            title = stringResource(R.string.output_profiles_preamp_title),
                            options = PreampOptionsDb,
                            selected = profile.preampDb?.toInt()?.coerceIn(-MaxPreampDb, MaxPreampDb),
                            label = {
                                if (it == null) stringResource(R.string.output_profiles_preamp_global)
                                else stringResource(R.string.output_profiles_preamp_value, it)
                            },
                            onSelect = { save(profile.copy(preampDb = it?.toDouble())) },
                            icon = Icons.Rounded.Tune,
                        )
                    }
                    row("cap_${output.key}") {
                        ChipsRow(
                            title = stringResource(R.string.output_profiles_cap_title),
                            options = CapOptionsPercent,
                            selected = nearestCap(profile.volumeCap),
                            label = {
                                if (it == 100) stringResource(R.string.output_profiles_cap_none)
                                else stringResource(R.string.output_profiles_cap_value, it)
                            },
                            onSelect = { save(profile.copy(volumeCap = it / 100.0)) },
                            icon = Icons.Rounded.VolumeDown,
                        )
                    }
                    row("copy_${output.key}") {
                        SettingsRow(
                            stringResource(R.string.output_profiles_use_current), icon = Icons.Rounded.ContentCopy,
                            subtitle = stringResource(R.string.output_profiles_use_current_subtitle),
                            onClick = {
                                save(
                                    profile.copy(
                                        eqEnabled = global.parametricEqEnabled,
                                        eqProfile = global.parametricEqProfile,
                                        crossfeed = global.crossfeedStrength,
                                    ),
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun nearestCap(cap: Double): Int = CapOptionsPercent.minBy { kotlin.math.abs(it - cap * 100.0) }

@Composable
private fun outputName(output: KnownOutput): String =
    output.name.ifBlank { stringResource(R.string.output_profiles_unnamed) }

@Composable
private fun kindLabel(output: KnownOutput): String = stringResource(
    when (OutputProfileController.kindOf(output.type)) {
        OutputKind.Bluetooth -> R.string.output_profiles_kind_bluetooth
        OutputKind.Usb -> R.string.output_profiles_kind_usb
        OutputKind.Hdmi -> R.string.output_profiles_kind_hdmi
        OutputKind.Speaker -> R.string.output_profiles_kind_speaker
        else -> R.string.output_profiles_kind_wired
    },
)

private fun kindIcon(output: KnownOutput) = when (OutputProfileController.kindOf(output.type)) {
    OutputKind.Bluetooth -> Icons.Rounded.BluetoothAudio
    OutputKind.Speaker, OutputKind.Hdmi -> Icons.Rounded.Speaker
    else -> Icons.Rounded.Headset
}

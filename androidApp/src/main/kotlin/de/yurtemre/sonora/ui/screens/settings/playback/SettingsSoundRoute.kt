package de.yurtemre.sonora.ui.screens.settings.playback

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.loudness.LibraryAnalysis
import de.yurtemre.sonora.shared.audio.GainMath
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.ReplayGainMode
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.screens.settings.SegmentedRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SliderRow
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Sound: volume levelling with its preamp and the loudness it needs, effects saved for songs, and the output quality. */
@Composable
fun SettingsSoundRoute(onBack: () -> Unit) {
    val repo: SettingsRepository = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val analysis: LibraryAnalysis = koinInject()
    val unmeasured by analysis.loudnessWaiting.collectAsStateWithLifecycle(null)
    val scope = rememberCoroutineScope()
    fun save(block: suspend SettingsRepository.() -> Unit) { scope.launch { repo.block() } }

    SettingsScaffold(stringResource(R.string.settings_hub_sound_title), onBack) {
        settingsGroup("volume", { stringResource(R.string.settings_section_volume) }) {
            row("replay_gain") {
                SegmentedRow(
                    title = stringResource(R.string.settings_replay_gain),
                    options = ReplayGainMode.entries,
                    selected = s.replayGainMode,
                    label = { replayGainLabel(it) },
                    onSelect = { save { setReplayGainMode(it) } },
                    icon = Icons.Rounded.GraphicEq,
                    subtitle = stringResource(R.string.settings_replay_gain_subtitle),
                )
            }
            row("replay_gain_preamp") {
                // An output profile can override it.
                SliderRow(
                    title = stringResource(R.string.settings_replay_gain_preamp),
                    value = s.replayGainPreampDb.toFloat(),
                    range = GainMath.PREAMP_MIN_DB.toFloat()..GainMath.PREAMP_MAX_DB.toFloat(),
                    step = 0.5f,
                    valueLabel = { stringResource(R.string.settings_replay_gain_preamp_value, it.toDouble()) },
                    onCommit = { save { setReplayGainPreampDb(it.toDouble()) } },
                    lessLabel = stringResource(R.string.settings_preamp_less),
                    moreLabel = stringResource(R.string.settings_preamp_more),
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    subtitle = stringResource(R.string.settings_replay_gain_preamp_subtitle),
                )
            }
            row("measure_loudness") {
                val about = stringResource(R.string.settings_measure_loudness_subtitle)
                val waiting = unmeasured?.let {
                    if (it > 0) pluralStringResource(R.plurals.settings_measure_loudness_waiting, it, it)
                    else stringResource(R.string.settings_measure_loudness_none)
                }
                SwitchRow(
                    stringResource(R.string.settings_measure_loudness_title), s.measureLoudness, { save { setMeasureLoudness(it) } },
                    icon = Icons.Rounded.Speed, subtitle = listOfNotNull(about, waiting).joinToString("\n"),
                )
            }
        }
        settingsGroup("song_effects") {
            row("song_effects_override") {
                SwitchRow(
                    stringResource(R.string.settings_song_effects_title), s.songEffectsOverride, { save { setSongEffectsOverride(it) } },
                    icon = Icons.Rounded.MusicNote, subtitle = stringResource(R.string.settings_song_effects_subtitle),
                )
            }
        }
        settingsGroup("quality") {
            row("hi_res_output") {
                SwitchRow(
                    stringResource(R.string.settings_hi_res_title), s.hiResOutput, { save { setHiResOutput(it) } },
                    icon = Icons.Rounded.HighQuality, subtitle = stringResource(R.string.settings_hi_res_subtitle),
                )
            }
        }
    }
}

@Composable
private fun replayGainLabel(mode: ReplayGainMode): String = stringResource(
    when (mode) {
        ReplayGainMode.Off -> R.string.settings_replay_gain_off
        ReplayGainMode.Track -> R.string.settings_replay_gain_track
        ReplayGainMode.Album -> R.string.settings_replay_gain_album
    },
)

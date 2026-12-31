package de.yurtemre.sonora.ui.screens.settings.playback

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.loudness.R128Scheduling
import de.yurtemre.sonora.shared.audio.GainMath
import de.yurtemre.sonora.shared.db.SongDao
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.ReplayGainMode
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.screens.settings.SegmentedRow
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SliderRow
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Sound: volume levelling with its preamp, and the on-device analysis it (and smart playlists) use. */
@Composable
fun SettingsSoundRoute(onBack: () -> Unit) {
    val repo: SettingsRepository = koinInject()
    val songDao: SongDao = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val waiting by songDao.observePendingScanCount().collectAsStateWithLifecycle(0)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val queuedMessage = stringResource(R.string.settings_loudness_now_queued)
    fun save(block: suspend SettingsRepository.() -> Unit) { scope.launch { repo.block() } }

    SettingsScaffold(stringResource(R.string.settings_hub_sound_title), onBack, snackbar) {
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
        settingsGroup(
            "analysis", { stringResource(R.string.settings_section_analysis) },
            note = { stringResource(R.string.settings_loudness_scan_subtitle) },
        ) {
            row("scan_loudness") {
                SwitchRow(
                    stringResource(R.string.settings_loudness_scan_title), s.scanLoudness, { save { setScanLoudness(it) } },
                    icon = Icons.Rounded.Speed,
                )
            }
            row("scan_loudness_now") {
                SettingsRow(
                    stringResource(R.string.settings_loudness_now_title), icon = Icons.Rounded.PlayArrow,
                    subtitle = if (waiting > 0) stringResource(R.string.settings_loudness_now_subtitle, waiting)
                    else stringResource(R.string.settings_loudness_now_none),
                    enabled = s.scanLoudness && waiting > 0,
                    onClick = {
                        R128Scheduling.scanNow(context)
                        scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(queuedMessage) }
                    },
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

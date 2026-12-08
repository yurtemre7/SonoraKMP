package de.yurtemre.sonora.ui.screens.settings.playback

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.HeadsetOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsPaused
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.shared.audio.GainMath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.loudness.R128Scheduling
import de.yurtemre.sonora.shared.db.SongDao
import de.yurtemre.sonora.shared.audio.TransitionFade
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.CrossfeedStrength
import de.yurtemre.sonora.shared.model.HeadsetAction
import de.yurtemre.sonora.shared.model.ReplayGainMode
import de.yurtemre.sonora.shared.queue.ResumeRule
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.screens.settings.ChoiceRow
import de.yurtemre.sonora.ui.screens.settings.ConnectedChoice
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsDivider
import de.yurtemre.sonora.ui.screens.settings.settingsHeader
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/*
 * SET-04 playback pages (audit/settings §5). The playback service collects [SettingsRepository.settings],
 * so each write reaches the running player immediately.
 */

/** Sound: volume levelling, skip silence and the fade between songs. */
@Composable
fun SettingsSoundRoute(onBack: () -> Unit, onOpenOutputProfiles: () -> Unit = {}) {
    val repo: SettingsRepository = koinInject()
    val songDao: SongDao = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val waiting by songDao.observePendingScanCount().collectAsStateWithLifecycle(0)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val queuedMessage = stringResource(R.string.settings_loudness_now_queued)
    fun save(block: suspend SettingsRepository.() -> Unit) { scope.launch { repo.block() } }
    val eq = rememberParametricEqController(s, snackbar)

    SettingsScaffold(stringResource(R.string.settings_hub_sound_title), onBack, snackbar) {
        item(key = "replay_gain") {
            SettingsRow(
                stringResource(R.string.settings_replay_gain), icon = Icons.Rounded.GraphicEq,
                subtitle = stringResource(R.string.settings_replay_gain_subtitle),
            )
        }
        item(key = "replay_gain_choice") {
            ConnectedChoice(
                options = ReplayGainMode.entries,
                selected = s.replayGainMode,
                onSelect = { save { setReplayGainMode(it) } },
                label = { replayGainLabel(it) },
            )
        }
        item(key = "replay_gain_preamp") {
            PreampSlider(s.replayGainPreampDb) { save { setReplayGainPreampDb(it) } }
        }
        item(key = "scan_loudness") {
            SwitchRow(
                stringResource(R.string.settings_loudness_scan_title), s.scanLoudness, { save { setScanLoudness(it) } },
                icon = Icons.Rounded.Speed, subtitle = stringResource(R.string.settings_loudness_scan_subtitle),
            )
        }
        item(key = "scan_loudness_now") {
            SettingsRow(
                stringResource(R.string.settings_loudness_now_title), icon = Icons.Rounded.PlayArrow,
                subtitle = if (waiting > 0) stringResource(R.string.settings_loudness_now_subtitle, waiting)
                else stringResource(R.string.settings_loudness_now_none),
                enabled = s.scanLoudness && waiting > 0,
                onClick = if (s.scanLoudness && waiting > 0) {
                    {
                        R128Scheduling.scanNow(context)
                        scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(queuedMessage) }
                    }
                } else null,
            )
        }
        item(key = "skip_silence") {
            SwitchRow(
                stringResource(R.string.settings_skip_silence), s.skipSilence, { save { setSkipSilence(it) } },
                icon = Icons.Rounded.SkipNext, subtitle = stringResource(R.string.settings_skip_silence_subtitle),
            )
        }
        item(key = "fade_between_songs") {
            ChoiceRow(
                title = stringResource(R.string.settings_fade_songs),
                options = TransitionFade.OPTIONS_SECONDS,
                // The repository snaps stored values to these options.
                selected = s.fadeBetweenSongsSeconds,
                label = { if (it == 0) stringResource(R.string.settings_off) else stringResource(R.string.settings_seconds, it) },
                onSelect = { save { setFadeBetweenSongsSeconds(it) } },
                icon = Icons.Rounded.VolumeDown,
                subtitle = stringResource(R.string.settings_fade_songs_subtitle),
            )
        }
        item(key = "overlap_crossfade") {
            SwitchRow(
                stringResource(R.string.settings_overlap_crossfade), s.overlapCrossfade, { save { setOverlapCrossfade(it) } },
                icon = Icons.Rounded.GraphicEq, subtitle = stringResource(R.string.settings_overlap_crossfade_subtitle),
            )
        }
        settingsDivider("parametric_eq")
        parametricEqSection(eq)
        settingsDivider("bt_patch")
        item(key = "bt_patch") {
            SwitchRow(
                stringResource(R.string.mfx_bluetooth_patch), s.bluetoothMfxPatch, { save { setBluetoothMfxPatch(it) } },
                icon = Icons.Rounded.BluetoothAudio, subtitle = stringResource(R.string.mfx_bluetooth_patch_subtitle),
            )
        }
        settingsDivider("crossfeed")
        item(key = "crossfeed") {
            SettingsRow(
                stringResource(R.string.crossfeed_title), icon = Icons.Rounded.Headset,
                subtitle = stringResource(R.string.crossfeed_subtitle),
            )
        }
        item(key = "crossfeed_choice") {
            ConnectedChoice(
                options = CrossfeedStrength.entries,
                selected = s.crossfeedStrength,
                onSelect = { save { setCrossfeedStrength(it) } },
                label = { crossfeedLabel(it) },
            )
        }
        if (s.crossfeedStrength != CrossfeedStrength.Off) {
            item(key = "crossfeed_headphones_only") {
                SwitchRow(
                    stringResource(R.string.crossfeed_headphones_only_title), s.crossfeedHeadphonesOnly,
                    { save { setCrossfeedHeadphonesOnly(it) } },
                    icon = Icons.Rounded.HeadsetOff, subtitle = stringResource(R.string.crossfeed_headphones_only_subtitle),
                )
            }
        }
        settingsDivider("output_profiles")
        item(key = "output_profiles") {
            SettingsRow(
                stringResource(R.string.output_profiles_title), icon = Icons.Rounded.BluetoothAudio,
                subtitle = stringResource(R.string.output_profiles_subtitle),
                chevron = true, onClick = onOpenOutputProfiles,
            )
        }
    }
}

/** Queue and resume: how the queue is shuffled and what survives closing the app. */
@Composable
fun SettingsQueueRoute(onBack: () -> Unit) {
    val repo: SettingsRepository = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()
    fun save(block: suspend SettingsRepository.() -> Unit) { scope.launch { repo.block() } }

    SettingsScaffold(stringResource(R.string.settings_hub_queue_title), onBack) {
        item(key = "smart_shuffle") {
            SwitchRow(
                stringResource(R.string.settings_smart_shuffle), s.smartShuffle, { save { setSmartShuffle(it) } },
                icon = Icons.Rounded.Shuffle, subtitle = stringResource(R.string.settings_smart_shuffle_subtitle),
            )
        }
        item(key = "record_flip_pause") {
            SwitchRow(
                stringResource(R.string.settings_record_flip_pause), s.recordFlipPause, { save { setRecordFlipPause(it) } },
                icon = Icons.Rounded.Album, subtitle = stringResource(R.string.settings_record_flip_pause_subtitle),
            )
        }
        item(key = "keep_playing") {
            SwitchRow(
                stringResource(R.string.settings_keep_playing), s.keepPlayingOnClose, { save { setKeepPlayingOnClose(it) } },
                icon = Icons.Outlined.PlayCircle, subtitle = stringResource(R.string.settings_keep_playing_subtitle),
            )
        }
        item(key = "restore_last") {
            SwitchRow(
                stringResource(R.string.settings_restore_last), s.restoreLastPlayedSong,
                { save { setRestoreLastPlayedSong(it) } },
                icon = Icons.Rounded.History, subtitle = stringResource(R.string.settings_restore_last_subtitle),
            )
        }
        item(key = "remember_position") {
            ChoiceRow(
                title = stringResource(R.string.settings_remember_position),
                options = ResumeRule.THRESHOLD_OPTIONS,
                // The repository snaps stored values to these options.
                selected = s.rememberPositionMinutes,
                label = {
                    if (it == 0) stringResource(R.string.settings_remember_position_never)
                    else stringResource(R.string.settings_minutes, it)
                },
                onSelect = { save { setRememberPositionMinutes(it) } },
                icon = Icons.Rounded.Bookmark,
                subtitle = stringResource(R.string.settings_remember_position_subtitle),
            )
        }
    }
}

/** Headphones and interruptions: what happens when audio devices come and go or another app makes a sound. */
@Composable
fun SettingsInterruptionsRoute(onBack: () -> Unit) {
    val repo: SettingsRepository = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()
    fun save(block: suspend SettingsRepository.() -> Unit) { scope.launch { repo.block() } }

    SettingsScaffold(stringResource(R.string.settings_hub_interruptions_title), onBack) {
        settingsHeader("headphones") { stringResource(R.string.settings_section_headphones) }
        item(key = "pause_on_disconnect") {
            SwitchRow(
                stringResource(R.string.settings_pause_on_disconnect), s.pauseOnDisconnect,
                { save { setPauseOnDisconnect(it) } }, icon = Icons.Rounded.HeadsetOff,
                subtitle = stringResource(R.string.settings_pause_on_disconnect_subtitle),
            )
        }
        item(key = "resume_on_connect") {
            SwitchRow(
                stringResource(R.string.settings_resume_on_connect), s.resumeOnConnect,
                { save { setResumeOnConnect(it) } }, icon = Icons.Rounded.Headset,
                subtitle = stringResource(R.string.settings_resume_on_connect_subtitle),
            )
        }

        settingsHeader("headset_buttons") { stringResource(R.string.settings_headset_buttons_header) }
        item(key = "headset_note") { SettingsNote(stringResource(R.string.settings_headset_buttons_note)) }
        item(key = "headset_double") {
            ChoiceRow(
                title = stringResource(R.string.settings_headset_double),
                options = HeadsetAction.entries, selected = s.headsetDoublePress,
                label = { headsetActionLabel(it, R.string.headset_action_default_next) },
                onSelect = { save { setHeadsetDoublePress(it) } }, icon = Icons.Rounded.Headset,
            )
        }
        item(key = "headset_triple") {
            ChoiceRow(
                title = stringResource(R.string.settings_headset_triple),
                options = HeadsetAction.entries, selected = s.headsetTriplePress,
                label = { headsetActionLabel(it, R.string.headset_action_default_previous) },
                onSelect = { save { setHeadsetTriplePress(it) } }, icon = Icons.Rounded.Headset,
            )
        }

        settingsHeader("playing") { stringResource(R.string.settings_section_while_playing) }
        item(key = "pause_on_duck") {
            SwitchRow(
                stringResource(R.string.settings_pause_on_duck), s.pauseOnDuck, { save { setPauseOnDuck(it) } },
                icon = Icons.Rounded.NotificationsPaused, subtitle = stringResource(R.string.settings_pause_on_duck_subtitle),
            )
        }
    }
}

/** Sleep timer defaults. */
@Composable
fun SettingsSleepTimerRoute(onBack: () -> Unit) {
    val repo: SettingsRepository = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()
    fun save(block: suspend SettingsRepository.() -> Unit) { scope.launch { repo.block() } }

    SettingsScaffold(stringResource(R.string.settings_section_sleep_timer), onBack) {
        item(key = "sleep_default") {
            ChoiceRow(
                title = stringResource(R.string.settings_sleep_default),
                options = AppSettings.SLEEP_TIMER_MINUTES_OPTIONS,
                // The repository snaps stored values to these options, so the default is always one of them.
                selected = s.sleepTimerDefaultMinutes,
                label = { stringResource(R.string.settings_minutes, it) },
                onSelect = { save { setSleepTimerDefaultMinutes(it) } },
                icon = Icons.Rounded.Timer,
                subtitle = stringResource(R.string.settings_sleep_default_subtitle),
            )
        }
        item(key = "sleep_fade") {
            ChoiceRow(
                title = stringResource(R.string.settings_sleep_fade),
                options = AppSettings.SLEEP_TIMER_FADE_OPTIONS,
                selected = s.sleepTimerFadeOutSeconds,
                label = { if (it == 0) stringResource(R.string.settings_off) else stringResource(R.string.settings_seconds, it) },
                onSelect = { save { setSleepTimerFadeOutSeconds(it) } },
                icon = Icons.Rounded.VolumeDown,
                subtitle = stringResource(R.string.settings_sleep_fade_subtitle),
            )
        }
        item(key = "finish_song") {
            SwitchRow(
                stringResource(R.string.settings_finish_song), s.sleepTimerFinishSong, { save { setSleepTimerFinishSong(it) } },
                icon = Icons.Rounded.MusicNote, subtitle = stringResource(R.string.settings_finish_song_subtitle),
            )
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

/** Global ReplayGain preamp: -12..+12 dB in 0.5 dB steps, written when the finger lifts (an output profile can override it). */
@Composable
private fun PreampSlider(valueDb: Double, onCommit: (Double) -> Unit) {
    var live by remember(valueDb) { mutableFloatStateOf(valueDb.toFloat()) }
    val steps = ((GainMath.PREAMP_MAX_DB - GainMath.PREAMP_MIN_DB) / 0.5).toInt() - 1
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.settings_replay_gain_preamp), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.settings_replay_gain_preamp_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.settings_replay_gain_preamp_value, live.toDouble()),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Slider(
            value = live,
            onValueChange = { live = it },
            onValueChangeFinished = { onCommit(live.toDouble()) },
            valueRange = GainMath.PREAMP_MIN_DB.toFloat()..GainMath.PREAMP_MAX_DB.toFloat(),
            steps = steps,
        )
    }
}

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

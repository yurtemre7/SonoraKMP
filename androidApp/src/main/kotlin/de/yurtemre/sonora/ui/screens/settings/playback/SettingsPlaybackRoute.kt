package de.yurtemre.sonora.ui.screens.settings.playback

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.JoinInner
import androidx.compose.material.icons.rounded.NotificationsPaused
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.audio.TransitionFade
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.queue.ResumeRule
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.navigation.SettingsBattery
import de.yurtemre.sonora.ui.screens.settings.ChipsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/*
 * SET-04 playback pages (audit/settings §5). The playback service collects [SettingsRepository.settings],
 * so each write reaches the running player immediately.
 */

/** Playback: how songs follow each other, how the queue is shuffled, what survives closing the app, and interruptions. */
@Composable
fun SettingsPlaybackRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val repo: SettingsRepository = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()
    fun save(block: suspend SettingsRepository.() -> Unit) { scope.launch { repo.block() } }

    SettingsScaffold(stringResource(R.string.playback), onBack) {
        settingsGroup("between", { stringResource(R.string.settings_section_between_songs) }) {
            row("fade_between_songs") {
                ChipsRow(
                    title = stringResource(R.string.settings_fade_songs),
                    options = TransitionFade.OPTIONS_SECONDS,
                    // The repository snaps stored values to these options.
                    selected = s.fadeBetweenSongsSeconds,
                    label = { secondsLabel(it) },
                    onSelect = { save { setFadeBetweenSongsSeconds(it) } },
                    icon = Icons.Rounded.VolumeDown,
                    subtitle = stringResource(R.string.settings_fade_songs_subtitle),
                )
            }
            row("overlap_crossfade") {
                SwitchRow(
                    stringResource(R.string.settings_overlap_crossfade), s.overlapCrossfade, { save { setOverlapCrossfade(it) } },
                    icon = Icons.Rounded.JoinInner, subtitle = stringResource(R.string.settings_overlap_crossfade_subtitle),
                )
            }
            row("skip_silence") {
                SwitchRow(
                    stringResource(R.string.settings_skip_silence), s.skipSilence, { save { setSkipSilence(it) } },
                    icon = Icons.Rounded.SkipNext, subtitle = stringResource(R.string.settings_skip_silence_subtitle),
                )
            }
        }
        settingsGroup("queue", { stringResource(R.string.settings_section_queue) }) {
            row("smart_shuffle") {
                SwitchRow(
                    stringResource(R.string.settings_smart_shuffle), s.smartShuffle, { save { setSmartShuffle(it) } },
                    icon = Icons.Rounded.Shuffle, subtitle = stringResource(R.string.settings_smart_shuffle_subtitle),
                )
            }
            row("record_flip_pause") {
                SwitchRow(
                    stringResource(R.string.settings_record_flip_pause), s.recordFlipPause, { save { setRecordFlipPause(it) } },
                    icon = Icons.Rounded.Album, subtitle = stringResource(R.string.settings_record_flip_pause_subtitle),
                )
            }
        }
        settingsGroup("resume", { stringResource(R.string.settings_section_resume) }) {
            row("restore_last") {
                SwitchRow(
                    stringResource(R.string.settings_restore_last), s.restoreLastPlayedSong, { save { setRestoreLastPlayedSong(it) } },
                    icon = Icons.Rounded.History, subtitle = stringResource(R.string.settings_restore_last_subtitle),
                )
            }
            row("remember_position") {
                ChipsRow(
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
        settingsGroup("background", { stringResource(R.string.settings_section_background) }) {
            row("keep_playing") {
                SwitchRow(
                    stringResource(R.string.settings_keep_playing), s.keepPlayingOnClose, { save { setKeepPlayingOnClose(it) } },
                    icon = Icons.Outlined.PlayCircle, subtitle = stringResource(R.string.settings_keep_playing_subtitle),
                )
            }
            row("pause_on_duck") {
                SwitchRow(
                    stringResource(R.string.settings_pause_on_duck), s.pauseOnDuck, { save { setPauseOnDuck(it) } },
                    icon = Icons.Rounded.NotificationsPaused, subtitle = stringResource(R.string.settings_pause_on_duck_subtitle),
                )
            }
            row("battery") {
                SettingsRow(
                    stringResource(R.string.settings_battery_title), icon = Icons.Rounded.BatterySaver,
                    subtitle = stringResource(R.string.settings_battery_subtitle), chevron = true,
                    onClick = { onNavigate(SettingsBattery) },
                )
            }
        }
    }
}

/** "Off" or "6 s". */
@Composable
internal fun secondsLabel(seconds: Int): String =
    if (seconds == 0) stringResource(R.string.settings_off) else stringResource(R.string.settings_seconds, seconds)

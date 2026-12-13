package de.yurtemre.sonora.ui.screens.settings.playback

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Timer
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.alarm.AlarmFormat
import de.yurtemre.sonora.alarm.AlarmStore
import de.yurtemre.sonora.shared.alarm.AlarmSchedule
import kotlinx.datetime.TimeZone
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.ReplayGainMode
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.navigation.SettingsAlarm
import de.yurtemre.sonora.ui.navigation.SettingsBattery
import de.yurtemre.sonora.ui.navigation.SettingsInterruptions
import de.yurtemre.sonora.ui.navigation.SettingsQueue
import de.yurtemre.sonora.ui.navigation.SettingsSleepTimer
import de.yurtemre.sonora.ui.navigation.SettingsSound
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import org.koin.compose.koinInject

/**
 * Playback hub (SET-04): one row per playback page, each with a live summary of what is switched on.
 * The pages themselves live in PlaybackPages.kt.
 */
@Composable
fun SettingsPlaybackRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val repo: SettingsRepository = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val allOff = stringResource(R.string.settings_hub_all_off)
    val alarmStore: AlarmStore = koinInject()
    val alarms by alarmStore.data.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val nextAlarm = remember(alarms) { AlarmSchedule.next(alarms, System.currentTimeMillis(), TimeZone.currentSystemDefault()) }
    val nextAlarmTime = nextAlarm?.let { next ->
        val local = java.util.Calendar.getInstance().apply { timeInMillis = next.atMs }
        AlarmFormat.time(context, local.get(java.util.Calendar.HOUR_OF_DAY), local.get(java.util.Calendar.MINUTE))
    }

    SettingsScaffold(stringResource(R.string.playback), onBack) {
        item(key = "sound") {
            SettingsRow(
                stringResource(R.string.settings_hub_sound_title), icon = Icons.Rounded.GraphicEq,
                subtitle = summary(
                    allOff,
                    if (s.replayGainMode != ReplayGainMode.Off) {
                        valueLabel(stringResource(R.string.settings_replay_gain), replayGainLabel(s.replayGainMode))
                    } else null,
                    if (s.skipSilence) stringResource(R.string.settings_skip_silence) else null,
                    if (s.parametricEqEnabled) stringResource(R.string.eq_switch_title) else null,
                    if (s.bluetoothMfxPatch) stringResource(R.string.mfx_bluetooth_patch) else null,
                    if (s.fadeBetweenSongsSeconds > 0) {
                        valueLabel(
                            stringResource(R.string.settings_fade_songs),
                            stringResource(R.string.settings_seconds, s.fadeBetweenSongsSeconds),
                        )
                    } else null,
                ),
                chevron = true,
                onClick = { onNavigate(SettingsSound) },
            )
        }
        item(key = "queue") {
            SettingsRow(
                stringResource(R.string.settings_hub_queue_title), icon = Icons.Rounded.Shuffle,
                subtitle = summary(
                    allOff,
                    if (s.smartShuffle) stringResource(R.string.settings_smart_shuffle) else null,
                    if (s.recordFlipPause) stringResource(R.string.settings_record_flip_pause) else null,
                    if (s.keepPlayingOnClose) stringResource(R.string.settings_keep_playing) else null,
                    if (s.restoreLastPlayedSong) stringResource(R.string.settings_restore_last) else null,
                ),
                chevron = true,
                onClick = { onNavigate(SettingsQueue) },
            )
        }
        item(key = "interruptions") {
            SettingsRow(
                stringResource(R.string.settings_hub_interruptions_title), icon = Icons.Rounded.Headset,
                subtitle = summary(
                    allOff,
                    if (s.pauseOnDisconnect) stringResource(R.string.settings_pause_on_disconnect) else null,
                    if (s.resumeOnConnect) stringResource(R.string.settings_resume_on_connect) else null,
                    if (s.pauseOnDuck) stringResource(R.string.settings_pause_on_duck) else null,
                ),
                chevron = true,
                onClick = { onNavigate(SettingsInterruptions) },
            )
        }
        item(key = "sleep") {
            SettingsRow(
                stringResource(R.string.settings_section_sleep_timer), icon = Icons.Rounded.Timer,
                subtitle = summary(
                    allOff,
                    stringResource(R.string.settings_minutes, s.sleepTimerDefaultMinutes),
                    if (s.sleepTimerFadeOutSeconds > 0) {
                        valueLabel(
                            stringResource(R.string.settings_sleep_fade),
                            stringResource(R.string.settings_seconds, s.sleepTimerFadeOutSeconds),
                        )
                    } else null,
                    if (s.sleepTimerFinishSong) stringResource(R.string.settings_finish_song) else null,
                ),
                chevron = true,
                onClick = { onNavigate(SettingsSleepTimer) },
            )
        }
        item(key = "alarm") {
            SettingsRow(
                stringResource(R.string.alarm_title), icon = Icons.Rounded.Alarm,
                subtitle = nextAlarmTime?.let { stringResource(R.string.alarm_hub_next, it) } ?: stringResource(R.string.alarm_hub_off),
                chevron = true,
                onClick = { onNavigate(SettingsAlarm) },
            )
        }
        item(key = "battery") {
            SettingsRow(
                stringResource(R.string.settings_battery_title), icon = Icons.Rounded.BatterySaver,
                subtitle = stringResource(R.string.settings_battery_subtitle),
                chevron = true,
                onClick = { onNavigate(SettingsBattery) },
            )
        }
        item(key = "notification_action") {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            de.yurtemre.sonora.ui.screens.settings.ChoiceRow(
                title = stringResource(R.string.settings_notification_action_title),
                subtitle = stringResource(R.string.settings_notification_action_subtitle),
                options = de.yurtemre.sonora.shared.model.NotificationAction.entries,
                selected = s.notificationAction,
                label = { notificationActionLabel(it) },
                onSelect = { scope.launch { repo.setNotificationAction(it) } },
                icon = Icons.Rounded.Notifications,
            )
        }
    }
}

@Composable
private fun notificationActionLabel(action: de.yurtemre.sonora.shared.model.NotificationAction): String = stringResource(
    when (action) {
        de.yurtemre.sonora.shared.model.NotificationAction.Close -> R.string.settings_notification_action_close
        de.yurtemre.sonora.shared.model.NotificationAction.Favorite -> R.string.settings_notification_action_favorite
        de.yurtemre.sonora.shared.model.NotificationAction.Repeat -> R.string.settings_notification_action_repeat
        de.yurtemre.sonora.shared.model.NotificationAction.Shuffle -> R.string.settings_notification_action_shuffle
        de.yurtemre.sonora.shared.model.NotificationAction.None -> R.string.settings_notification_action_none
    },
)

/** The non-null [parts] joined with a middle dot, or [empty] when none is set. */
private fun summary(empty: String, vararg parts: String?): String = parts.filterNotNull().joinToString(" · ").ifEmpty { empty }

/** "Name: value", with the locale's own punctuation. */
@Composable
private fun valueLabel(name: String, value: String): String = stringResource(R.string.settings_hub_value, name, value)

@Composable
internal fun replayGainLabel(mode: ReplayGainMode): String = stringResource(
    when (mode) {
        ReplayGainMode.Off -> R.string.settings_replay_gain_off
        ReplayGainMode.Track -> R.string.settings_replay_gain_track
        ReplayGainMode.Album -> R.string.settings_replay_gain_album
    },
)

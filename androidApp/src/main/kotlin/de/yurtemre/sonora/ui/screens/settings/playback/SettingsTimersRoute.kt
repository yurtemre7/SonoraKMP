package de.yurtemre.sonora.ui.screens.settings.playback

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.alarm.AlarmFormat
import de.yurtemre.sonora.alarm.AlarmStore
import de.yurtemre.sonora.shared.alarm.AlarmSchedule
import de.yurtemre.sonora.shared.alarm.AlarmsData
import de.yurtemre.sonora.shared.jam.apply
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.navigation.SettingsAlarm
import de.yurtemre.sonora.ui.screens.settings.ChipsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import io.ktor.client.request.get
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import org.koin.compose.koinInject

/** Sleep timer defaults and the way to the wake-up alarm (SET-12). */
@Composable
fun SettingsTimersRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val repo: SettingsRepository = koinInject()
    val alarmStore: AlarmStore = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val alarms by alarmStore.data.collectAsStateWithLifecycle()
    val nextAlarm = nextAlarmTime(alarms)
    val scope = rememberCoroutineScope()
    fun save(block: suspend SettingsRepository.() -> Unit) { scope.launch { repo.block() } }

    SettingsScaffold(stringResource(R.string.settings_hub_timers_title), onBack) {
        settingsGroup("sleep", { stringResource(R.string.settings_section_sleep_timer) }) {
            row("sleep_default") {
                ChipsRow(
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
            row("sleep_fade") {
                ChipsRow(
                    title = stringResource(R.string.settings_sleep_fade),
                    options = AppSettings.SLEEP_TIMER_FADE_OPTIONS,
                    selected = s.sleepTimerFadeOutSeconds,
                    label = { secondsLabel(it) },
                    onSelect = { save { setSleepTimerFadeOutSeconds(it) } },
                    icon = Icons.Rounded.VolumeDown,
                    subtitle = stringResource(R.string.settings_sleep_fade_subtitle),
                )
            }
            row("finish_song") {
                SwitchRow(
                    stringResource(R.string.settings_finish_song), s.sleepTimerFinishSong, { save { setSleepTimerFinishSong(it) } },
                    icon = Icons.Rounded.MusicNote, subtitle = stringResource(R.string.settings_finish_song_subtitle),
                )
            }
        }
        settingsGroup("alarm", { stringResource(R.string.alarm_title) }) {
            row("alarms") {
                SettingsRow(
                    stringResource(R.string.alarm_section_alarms), icon = Icons.Rounded.Alarm,
                    subtitle = nextAlarm?.let { stringResource(R.string.alarm_hub_next, it) } ?: stringResource(R.string.alarm_hub_off),
                    chevron = true, onClick = { onNavigate(SettingsAlarm) },
                )
            }
        }
    }
}

/** Clock time of the next alarm, or null when none is set. */
@Composable
internal fun nextAlarmTime(alarms: AlarmsData): String? {
    val context = LocalContext.current
    val next = remember(alarms) { AlarmSchedule.next(alarms, System.currentTimeMillis(), TimeZone.currentSystemDefault()) } ?: return null
    val local = java.util.Calendar.getInstance().apply { timeInMillis = next.atMs }
    return AlarmFormat.time(context, local.get(java.util.Calendar.HOUR_OF_DAY), local.get(java.util.Calendar.MINUTE))
}

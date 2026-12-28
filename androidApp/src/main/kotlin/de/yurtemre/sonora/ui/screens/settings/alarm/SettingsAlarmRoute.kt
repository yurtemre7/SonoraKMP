package de.yurtemre.sonora.ui.screens.settings.alarm

import android.Manifest
import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.alarm.AlarmFormat
import de.yurtemre.sonora.alarm.AlarmPermissions
import de.yurtemre.sonora.alarm.AlarmScheduler
import de.yurtemre.sonora.alarm.AlarmStore
import de.yurtemre.sonora.shared.alarm.Alarm
import de.yurtemre.sonora.shared.alarm.AlarmSchedule
import de.yurtemre.sonora.shared.alarm.AlarmsData
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.queue.isEmpty
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.ui.components.jsonSaver
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import org.koin.compose.koinInject

/** What the rationale dialog explains before the system asks. */
private enum class Rationale { Notifications, FullScreen }

/**
 * Wake-up alarm (roadmap 50): the list of alarms with an on/off switch each, an editor sheet and the two optional
 * permissions, each asked for with an in-app rationale first. Alarms live in [AlarmStore]; every change re-arms the
 * one system alarm through [AlarmScheduler].
 */
@Composable
fun SettingsAlarmRoute(onBack: () -> Unit) {
    val store: AlarmStore = koinInject()
    val scheduler: AlarmScheduler = koinInject()
    val library: LibraryRepository = koinInject()
    val playlistRepo: PlaylistRepository = koinInject()
    val data by store.data.collectAsStateWithLifecycle()
    val songs by library.allSongs.collectAsStateWithLifecycle(emptyList<Song>())
    val playlists by playlistRepo.playlists.collectAsStateWithLifecycle(emptyList<Playlist>())
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var editing by rememberSaveable(stateSaver = jsonSaver<Alarm?>()) { mutableStateOf<Alarm?>(null) }
    var editingIsNew by rememberSaveable { mutableStateOf(false) }
    var rationale by remember { mutableStateOf<Rationale?>(null) }
    var askedThisVisit by rememberSaveable { mutableStateOf(false) }
    var notificationsOk by remember { mutableStateOf(AlarmPermissions.notificationsGranted(context)) }
    var fullScreenOk by remember { mutableStateOf(AlarmPermissions.fullScreenAllowed(context)) }
    // The user comes back from the system settings: read both again.
    LifecycleResumeEffect(Unit) {
        notificationsOk = AlarmPermissions.notificationsGranted(context)
        fullScreenOk = AlarmPermissions.fullScreenAllowed(context)
        onPauseOrDispose { }
    }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsOk = granted
        if (!fullScreenOk) rationale = Rationale.FullScreen
    }

    fun mutate(change: (AlarmsData) -> AlarmsData) {
        scope.launch(Dispatchers.IO) {
            store.update(change)
            scheduler.reschedule()
        }
    }

    /** After an alarm was switched on or saved: explain what is missing, once per visit, never as a wall of dialogs. */
    fun askForMissingPermissions() {
        if (askedThisVisit) return
        val next = when {
            !notificationsOk -> Rationale.Notifications
            !fullScreenOk -> Rationale.FullScreen
            else -> null
        }
        if (next != null) {
            askedThisVisit = true
            rationale = next
        }
    }

    val next = remember(data) { AlarmSchedule.next(data, System.currentTimeMillis(), TimeZone.currentSystemDefault()) }
    val now = System.currentTimeMillis()

    SettingsScaffold(stringResource(R.string.alarm_title), onBack) {
        item(key = "explainer") { SettingsNote(stringResource(R.string.alarm_explainer)) }
        if (next != null) {
            settingsGroup("next_group") {
                row("next") {
                    SettingsRow(
                        stringResource(R.string.alarm_next_ring, durationLabel((next.atMs - now).coerceAtLeast(0))),
                        icon = Icons.Rounded.Alarm,
                    )
                }
            }
        }
        settingsGroup("alarms", { stringResource(R.string.alarm_section_alarms) }) {
            if (data.alarms.isEmpty()) {
                row("empty") {
                    SettingsRow(
                        stringResource(R.string.alarm_empty_title),
                        subtitle = stringResource(R.string.alarm_empty_subtitle),
                    )
                }
            }
            data.alarms.sortedWith(compareBy({ it.hour }, { it.minute })).forEach { alarm ->
                row(alarm.id) {
                    val time = AlarmFormat.time(context, alarm.hour, alarm.minute)
                    val source = sourceSummary(alarm.source, songs, playlists)
                    SettingsRow(
                        title = time,
                        subtitle = listOf(alarm.label, repeatSummary(alarm.repeatDays), source.text).filter { it.isNotBlank() }.joinToString(" · "),
                        enabled = true,
                        onClick = {
                            editingIsNew = false
                            editing = alarm
                        },
                        trailing = {
                            val description = stringResource(R.string.alarm_switch_description, time)
                            Switch(
                                checked = alarm.enabled,
                                onCheckedChange = { on ->
                                    mutate { it.setEnabled(alarm.id, on) }
                                    if (on) askForMissingPermissions()
                                },
                                modifier = Modifier.semantics { contentDescription = description },
                            )
                        },
                    )
                }
            }
            row("add") {
                SettingsRow(
                    stringResource(R.string.alarm_add),
                    icon = Icons.Rounded.Add,
                    onClick = {
                        editingIsNew = true
                        editing = Alarm(id = System.currentTimeMillis().toString(), hour = 7, minute = 0)
                    },
                )
            }
        }
        settingsGroup("permissions", { stringResource(R.string.alarm_section_permissions) }, note = { stringResource(R.string.alarm_battery_note) }) {
            row("perm_notifications") {
                SettingsRow(
                    stringResource(R.string.alarm_perm_notifications_title),
                    icon = Icons.Rounded.NotificationsActive,
                    subtitle = stringResource(if (notificationsOk) R.string.alarm_perm_notifications_ok else R.string.alarm_perm_notifications_missing),
                    onClick = if (notificationsOk) null else ({ rationale = Rationale.Notifications }),
                )
            }
            row("perm_fullscreen") {
                SettingsRow(
                    stringResource(R.string.alarm_perm_fullscreen_title),
                    icon = Icons.Rounded.Fullscreen,
                    subtitle = stringResource(if (fullScreenOk) R.string.alarm_perm_fullscreen_ok else R.string.alarm_perm_fullscreen_missing),
                    onClick = if (fullScreenOk) null else ({ rationale = Rationale.FullScreen }),
                )
            }
        }
    }

    editing?.let { alarm ->
        AlarmEditorSheet(
            alarm = alarm,
            isNew = editingIsNew,
            songs = songs,
            playlists = playlists,
            onSave = { saved ->
                mutate { it.upsert(saved) }
                editing = null
                askForMissingPermissions()
            },
            onDelete = if (editingIsNew) null else ({
                mutate { it.delete(alarm.id) }
                editing = null
            }),
            onDismiss = { editing = null },
        )
    }

    rationale?.let { which ->
        val notifications = which == Rationale.Notifications
        AlertDialog(
            onDismissRequest = { rationale = null },
            title = { Text(stringResource(if (notifications) R.string.alarm_perm_notifications_title else R.string.alarm_perm_fullscreen_title)) },
            text = { Text(stringResource(if (notifications) R.string.alarm_perm_notifications_body else R.string.alarm_perm_fullscreen_body)) },
            confirmButton = {
                TextButton(onClick = {
                    rationale = null
                    if (notifications) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        try {
                            context.startActivity(AlarmPermissions.fullScreenSettingsIntent(context))
                        } catch (_: ActivityNotFoundException) {
                        }
                    }
                }) { Text(stringResource(R.string.alarm_perm_allow)) }
            },
            dismissButton = { TextButton(onClick = { rationale = null }) { Text(stringResource(R.string.alarm_perm_not_now)) } },
        )
    }
}

/** "Rings in 7 h 30 min". */
@Composable
private fun durationLabel(ms: Long): String {
    val minutes = ms / 60_000
    val days = minutes / (24 * 60)
    val hours = minutes % (24 * 60) / 60
    val mins = minutes % 60
    return when {
        days > 0 -> stringResource(R.string.alarm_duration_days_hours, days.toInt(), hours.toInt())
        hours > 0 -> stringResource(R.string.alarm_duration_hours_minutes, hours.toInt(), mins.toInt())
        mins > 0 -> stringResource(R.string.alarm_duration_minutes, mins.toInt())
        else -> stringResource(R.string.alarm_duration_less_than_minute)
    }
}

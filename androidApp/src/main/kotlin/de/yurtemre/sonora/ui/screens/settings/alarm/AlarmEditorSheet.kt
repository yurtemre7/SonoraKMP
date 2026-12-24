package de.yurtemre.sonora.ui.screens.settings.alarm

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.alarm.AlarmFormat
import de.yurtemre.sonora.shared.alarm.Alarm
import de.yurtemre.sonora.shared.alarm.AlarmDays
import de.yurtemre.sonora.shared.alarm.AlarmSource
import de.yurtemre.sonora.shared.alarm.AlarmSourceResolver
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.jsonSaver
import de.yurtemre.sonora.ui.format.appLocale
import de.yurtemre.sonora.ui.screens.settings.ChoiceRow
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.sheets.EditorBottomSheet

/** Which kind of source an alarm wakes the user with. */
internal enum class SourceKind { Default, Song, Playlist, Album }

internal fun AlarmSource.kind(): SourceKind = when (this) {
    AlarmSource.DefaultSound -> SourceKind.Default
    is AlarmSource.Song -> SourceKind.Song
    is AlarmSource.Playlist -> SourceKind.Playlist
    is AlarmSource.Album -> SourceKind.Album
}

/** A short text for the source and whether it can no longer be found in the library (the system sound rings then). */
internal data class SourceSummary(val text: String, val missing: Boolean)

@Composable
internal fun sourceSummary(source: AlarmSource, songs: List<Song>, playlists: List<Playlist>): SourceSummary {
    val name: String? = when (source) {
        AlarmSource.DefaultSound -> return SourceSummary(stringResource(R.string.alarm_source_default), false)
        is AlarmSource.Song -> songs.firstOrNull { it.id == source.id }?.title
        is AlarmSource.Playlist -> playlists.firstOrNull { it.id == source.id }?.name
        is AlarmSource.Album -> source.name.takeIf { AlarmSourceResolver.resolve(source, songs, playlists) != null }
    }
    if (name == null) return SourceSummary(stringResource(R.string.alarm_source_missing), true)
    val res = when (source) {
        is AlarmSource.Song -> R.string.alarm_source_song_value
        is AlarmSource.Playlist -> R.string.alarm_source_playlist_value
        else -> R.string.alarm_source_album_value
    }
    return SourceSummary(stringResource(res, name), false)
}

/** "Once", "Every day", "Weekdays", "Weekends" or the chosen days, Monday first. */
@Composable
internal fun repeatSummary(mask: Int): String {
    val locale = LocalContext.current.appLocale()
    return when (mask) {
        0 -> stringResource(R.string.alarm_repeat_once)
        AlarmDays.ALL -> stringResource(R.string.alarm_repeat_daily)
        AlarmDays.WEEKDAYS -> stringResource(R.string.alarm_repeat_weekdays)
        AlarmDays.WEEKEND -> stringResource(R.string.alarm_repeat_weekend)
        else -> AlarmDays.days(mask).joinToString(", ") { AlarmFormat.shortDay(locale, it.ordinal + 1) }
    }
}

/** Editor for one alarm: time, repeat days, label, source, fade-in and snooze length. Saving switches the alarm on. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AlarmEditorSheet(
    alarm: Alarm,
    isNew: Boolean,
    songs: List<Song>,
    playlists: List<Playlist>,
    onSave: (Alarm) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val locale = context.appLocale()
    var draft by rememberSaveable(stateSaver = jsonSaver<Alarm>()) { mutableStateOf(alarm) }
    val time = rememberTimePickerState(alarm.hour, alarm.minute, DateFormat.is24HourFormat(context))
    var picking by remember { mutableStateOf<SourceKind?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    val dirty = draft != alarm || time.hour != alarm.hour || time.minute != alarm.minute
    EditorBottomSheet(dirty = dirty, busy = false, onDismiss = onDismiss) { leave ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(if (isNew) R.string.alarm_new_title else R.string.alarm_edit_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(stringResource(R.string.alarm_set_time), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TimeInput(state = time)

            Text(stringResource(R.string.alarm_repeat), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AlarmDays.days(AlarmDays.ALL).forEach { day ->
                    FilterChip(
                        selected = AlarmDays.contains(draft.repeatDays, day),
                        onClick = { draft = draft.copy(repeatDays = AlarmDays.toggle(draft.repeatDays, day)) },
                        label = { Text(AlarmFormat.shortDay(locale, day.ordinal + 1)) },
                    )
                }
            }
            Text(repeatSummary(draft.repeatDays), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            OutlinedTextField(
                value = draft.label,
                onValueChange = { draft = draft.copy(label = it.take(Alarm.MAX_LABEL)) },
                label = { Text(stringResource(R.string.alarm_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            ChoiceRow(
                title = stringResource(R.string.alarm_source),
                options = SourceKind.entries,
                selected = draft.source.kind(),
                label = { kind ->
                    stringResource(
                        when (kind) {
                            SourceKind.Default -> R.string.alarm_source_default
                            SourceKind.Song -> R.string.alarm_source_song
                            SourceKind.Playlist -> R.string.alarm_source_playlist
                            SourceKind.Album -> R.string.alarm_source_album
                        },
                    )
                },
                onSelect = { kind ->
                    if (kind == SourceKind.Default) draft = draft.copy(source = AlarmSource.DefaultSound) else picking = kind
                },
            )
            if (draft.source != AlarmSource.DefaultSound) {
                val summary = sourceSummary(draft.source, songs, playlists)
                SettingsRow(summary.text, onClick = { picking = draft.source.kind() })
                if (summary.missing) SettingsNote(stringResource(R.string.alarm_source_missing))
            }

            ChoiceRow(
                title = stringResource(R.string.alarm_fade_in),
                options = (Alarm.FADE_CHOICES_SEC + draft.fadeInSec).distinct().sorted(),
                selected = draft.fadeInSec,
                label = { sec ->
                    when {
                        sec == 0 -> stringResource(R.string.settings_off)
                        sec < 60 -> stringResource(R.string.settings_seconds, sec)
                        else -> stringResource(R.string.settings_minutes, sec / 60)
                    }
                },
                onSelect = { draft = draft.copy(fadeInSec = it) },
            )
            ChoiceRow(
                title = stringResource(R.string.alarm_snooze_length),
                options = (Alarm.SNOOZE_CHOICES_MINUTES + draft.snoozeMinutes).distinct().sorted(),
                selected = draft.snoozeMinutes,
                label = { stringResource(R.string.settings_minutes, it) },
                onSelect = { draft = draft.copy(snoozeMinutes = it) },
            )

            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onDelete != null) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { leave(onDismiss) }) { Text(stringResource(R.string.cancel)) }
                Button(onClick = { onSave(draft.copy(hour = time.hour, minute = time.minute, enabled = true)) }) {
                    Text(stringResource(R.string.save))
                }
            }
        }
    }

    picking?.let { kind ->
        AlarmSourcePicker(
            kind = kind,
            songs = songs,
            playlists = playlists,
            onPick = {
                draft = draft.copy(source = it)
                picking = null
            },
            onDismiss = { picking = null },
        )
    }

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.alarm_delete_title)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

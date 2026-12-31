package de.yurtemre.sonora.ui.sheets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.components.ConfirmDialog
import de.yurtemre.sonora.ui.components.DialogAction
import de.yurtemre.sonora.ui.components.SonoraDialog
import de.yurtemre.sonora.ui.format.DurationFormat
import de.yurtemre.sonora.shared.library.notes.LinerNote
import de.yurtemre.sonora.shared.library.notes.LinerNotes
import de.yurtemre.sonora.ui.theme.tabular
import java.util.Locale

/** What the note dialog edits: a new note (optionally at a known file position) or an existing one. */
internal sealed interface NoteEdit {
    data class New(val positionMs: Long?) : NoteEdit
    data class Existing(val note: LinerNote) : NoteEdit
}

/** `m:ss`, plus `.mmm` only when the position is not a whole second, so editing never rounds a note. */
internal fun noteTime(ms: Long): String {
    val t = ms.coerceAtLeast(0L)
    return DurationFormat.clockMs(t) + if (t % 1000 != 0L) String.format(Locale.ROOT, ".%03d", t % 1000) else ""
}

/** "Add at current position" (only while this song plays) and "Add at a time". */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LinerNoteActions(canAddHere: Boolean, onAddHere: () -> Unit, onAddAt: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalButton(
            onClick = onAddHere,
            enabled = canAddHere,
            modifier = Modifier.heightIn(min = 48.dp),
            shapes = ButtonDefaults.shapes(),
            contentPadding = ButtonDefaults.SmallContentPadding,
        ) { Text(stringResource(R.string.notes_add_here), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        TextButton(onClick = onAddAt, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.notes_add_at), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** One note: time and text; tapping edits it. */
@Composable
internal fun LinerNoteRow(note: LinerNote, onClick: () -> Unit) {
    val time = noteTime(note.positionMs)
    val action = stringResource(R.string.notes_edit_action, time)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClickLabel = action, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(time, style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(note.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 4, overflow = TextOverflow.Ellipsis)
    }
}

/** Add / edit dialog: a typed time (`m:ss`, `h:mm:ss`, optional `.t`) and up to [LinerNotes.MAX_TEXT] characters. */
@Composable
internal fun LinerNoteDialog(
    edit: NoteEdit,
    onSave: (positionMs: Long, text: String) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val initialMs = when (edit) {
        is NoteEdit.New -> edit.positionMs ?: 0L
        is NoteEdit.Existing -> edit.note.positionMs
    }
    var timeText by remember(edit) { mutableStateOf(noteTime(initialMs)) }
    var text by remember(edit) { mutableStateOf((edit as? NoteEdit.Existing)?.note?.text.orEmpty()) }
    var confirmDelete by remember(edit) { mutableStateOf(false) }
    val parsed = LinerNotes.parseTime(timeText)
    val canSave = parsed != null && text.isNotBlank()
    SonoraDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (edit is NoteEdit.Existing) R.string.notes_dialog_edit else R.string.notes_dialog_new))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = timeText,
                    onValueChange = { if (it.length <= 12) timeText = it },
                    label = { Text(stringResource(R.string.notes_field_time)) },
                    isError = parsed == null,
                    supportingText = { if (parsed == null) Text(stringResource(R.string.notes_time_invalid)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= LinerNotes.MAX_TEXT) text = it },
                    label = { Text(stringResource(R.string.notes_field_text)) },
                    supportingText = { Text(stringResource(R.string.notes_counter, text.length, LinerNotes.MAX_TEXT)) },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirm = DialogAction(stringResource(R.string.save), enabled = canSave) { parsed?.let { onSave(it, text) } },
        other = onDelete?.let { DialogAction(stringResource(R.string.delete), destructive = true) { confirmDelete = true } },
        dismiss = DialogAction(stringResource(R.string.cancel), onClick = onDismiss),
    )
    if (confirmDelete && onDelete != null) {
        ConfirmDialog(
            title = stringResource(R.string.notes_delete_title),
            message = stringResource(R.string.notes_delete_body),
            onConfirm = onDelete,
            onDismiss = { confirmDelete = false },
            confirmLabel = stringResource(R.string.delete),
            destructive = true,
        )
    }
}

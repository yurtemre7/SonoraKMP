package de.yurtemre.sonora.ui.screens.folders

import android.content.res.Resources
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.fileops.DeleteResult
import de.yurtemre.sonora.shared.fileops.FileNaming
import de.yurtemre.sonora.shared.fileops.Refusal
import de.yurtemre.sonora.shared.fileops.RenameProblem
import de.yurtemre.sonora.shared.fileops.RenameResult
import de.yurtemre.sonora.shared.model.Song

/** Rename dialog: edits the name without its extension, which stays as it is. Confirm is off for unusable names. */
@Composable
fun RenameFileDialog(song: Song, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val base = FileNaming.baseName(song.filePath)
    val ext = FileNaming.extension(song.filePath)
    var value by remember(song.filePath) { mutableStateOf(TextFieldValue(base, TextRange(0, base.length))) }
    val check = FileNaming.check(value.text)
    val unchanged = value.text.trim() == base
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.fileops_rename_title)) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(stringResource(R.string.fileops_rename_label)) },
                singleLine = true,
                isError = check != FileNaming.NameCheck.Ok && value.text.isNotEmpty(),
                supportingText = {
                    when {
                        check != FileNaming.NameCheck.Ok && value.text.isNotEmpty() ->
                            Text(stringResource(R.string.fileops_rename_invalid), color = MaterialTheme.colorScheme.error)
                        ext.isNotEmpty() -> Text(stringResource(R.string.fileops_rename_ext_kept, ext))
                    }
                },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value.text.trim()) }, enabled = check == FileNaming.NameCheck.Ok && !unchanged) {
                Text(stringResource(R.string.fileops_rename_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Delete confirmation: the count and where the songs go (the app trash, 30 days). */
@Composable
fun DeleteFilesDialog(songs: List<Song>, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val what = if (songs.size == 1) FileNaming.fileName(songs.first().filePath) else pluralStringResource(R.plurals.song_count, songs.size, songs.size)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.fileops_delete_title, songs.size, songs.size)) },
        text = { Text(stringResource(R.string.fileops_delete_body, what)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.fileops_delete_confirm), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Plain-language message of a refused action; null when the caller handles it itself (missing access, empty). */
fun refusalMessage(refusal: Refusal, resources: Resources): String? = when (refusal) {
    Refusal.Playing -> resources.getString(R.string.fileops_playing_now)
    Refusal.TransferRunning -> resources.getString(R.string.fileops_transfer_running)
    Refusal.VirtualTrack -> resources.getString(R.string.fileops_virtual_track)
    Refusal.NoAccess, Refusal.Empty -> null
}

fun renameMessage(result: RenameResult, resources: Resources): String? = when (result) {
    is RenameResult.Done -> resources.getString(
        R.string.fileops_rename_done, FileNaming.fileName(result.oldToNew.values.first()),
    )
    is RenameResult.Refused -> refusalMessage(result.reason, resources)
    is RenameResult.Problem -> resources.getString(
        when (result.problem) {
            RenameProblem.InvalidName -> R.string.fileops_rename_invalid
            RenameProblem.Unchanged -> R.string.fileops_rename_unchanged
            RenameProblem.SourceMissing -> R.string.fileops_rename_missing
            RenameProblem.TargetExists -> R.string.fileops_rename_exists
        },
    )
    RenameResult.Failed -> resources.getString(R.string.fileops_rename_failed)
}

/** Message for a delete that moved nothing; null when it moved something (the caller shows the undo snackbar). */
fun deleteFailureMessage(result: DeleteResult, resources: Resources): String? = when (result) {
    is DeleteResult.Refused -> refusalMessage(result.reason, resources)
    is DeleteResult.Partial -> if (result.entries.isEmpty()) resources.getString(R.string.fileops_delete_failed) else null
    is DeleteResult.Done -> null
}

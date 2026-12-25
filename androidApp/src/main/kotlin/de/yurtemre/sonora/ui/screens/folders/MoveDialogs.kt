package de.yurtemre.sonora.ui.screens.folders

import android.content.res.Resources
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.files.MoveProgress
import de.yurtemre.sonora.shared.fileops.MoveProblem
import de.yurtemre.sonora.shared.fileops.MoveResult
import de.yurtemre.sonora.shared.library.FolderBrowser
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.SelectionAction
import de.yurtemre.sonora.ui.components.SelectionBar
import de.yurtemre.sonora.ui.components.SelectionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun moveMessage(result: MoveResult, resources: Resources, count: Int): String? = when (result) {
    is MoveResult.Done -> resources.getQuantityString(R.plurals.fileops_moved, count, count)
    is MoveResult.Refused -> refusalMessage(result.reason, resources)
    is MoveResult.Problem -> resources.getString(
        when (result.problem) {
            MoveProblem.SameFolder -> R.string.fileops_move_same_folder
            MoveProblem.DestinationMissing -> R.string.fileops_move_dest_missing
            MoveProblem.SourceMissing -> R.string.fileops_rename_missing
        },
    )
    is MoveResult.Partial ->
        if (result.moved == result.total) resources.getQuantityString(R.plurals.fileops_moved, result.total, result.total)
        else resources.getString(R.string.fileops_move_partial, result.moved, result.total)
    MoveResult.Failed -> resources.getString(R.string.fileops_move_failed)
}

/**
 * Destination picker for Move: walks the library's folder tree (folders that hold songs, from [root] down) and offers
 * [onOther] (the system folder picker) for any other folder. Choosing a folder only hands its path back; the caller
 * asks for confirmation.
 */
@Composable
fun MoveDestinationDialog(
    songs: List<Song>,
    root: String,
    start: String,
    onChoose: (String) -> Unit,
    onOther: () -> Unit,
    onDismiss: () -> Unit,
) {
    var opened by remember { mutableStateOf(if (FolderBrowser.isInside(start, root)) FolderBrowser.normalize(start) else root) }
    // The folder on screen changes together with its subfolders, which are read off the main thread; null until the first are there.
    val shown by produceState<FolderBrowser.Listing?>(null, songs, opened) {
        value = withContext(Dispatchers.Default) { FolderBrowser.listing(songs, opened) }
    }
    val current = shown?.path ?: opened
    val folders = shown?.folders
    val positions = rememberSaveableStateHolder() // one list position per folder, as in the browser
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.fileops_move_title)) },
        text = {
            positions.SaveableStateProvider(current) { LazyColumn {
                item(key = "here") {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (current != root) {
                            IconButton(onClick = { opened = FolderBrowser.parentOf(current) }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.fileops_move_up))
                            }
                        }
                        Text(current, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (folders?.isEmpty() == true) {
                    item(key = "none") { Text(stringResource(R.string.fileops_move_no_subfolders), style = MaterialTheme.typography.bodyMedium) }
                }
                items(folders.orEmpty(), key = { it.path }) { folder ->
                    ListItem(
                        headlineContent = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingContent = { Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable { positions.removeState(folder.path); opened = folder.path },
                    )
                }
            } }
        },
        confirmButton = {
            // Off while a tapped folder is still being read: "here" would be the one before it.
            TextButton(onClick = { onChoose(current) }, enabled = shown?.path == FolderBrowser.normalize(opened)) {
                Text(stringResource(R.string.fileops_move_here))
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onOther) { Text(stringResource(R.string.fileops_move_other)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

/** Move confirmation: the count and the destination. */
@Composable
fun ConfirmMoveDialog(count: Int, dest: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.fileops_move_confirm_title, count, count)) },
        text = { Text(stringResource(R.string.fileops_move_confirm_body, dest)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.fileops_move_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** How far a running move is. It stays at the bottom of the folder browser until the move ends. */
@Composable
fun MoveProgressBar(progress: MoveProgress, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.fileops_move_progress, progress.done, progress.total),
                style = MaterialTheme.typography.labelLarge,
            )
            LinearProgressIndicator(
                progress = { if (progress.total > 0) progress.done.toFloat() / progress.total else 0f },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * Action bar of the folder browser's multi-select: same look and [SelectionState] as `MultiSelectActionBar`, whose
 * queue and playlist actions do not fit next to the file actions. Rename shows for one song only.
 */
@Composable
fun FileSelectionBar(
    selection: SelectionState,
    onSelectAll: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val n = selection.count
    val actions = buildList {
        add(SelectionAction(Icons.Rounded.SelectAll, stringResource(R.string.selection_select_all), onClick = onSelectAll))
        if (n == 1) add(SelectionAction(Icons.Rounded.Edit, stringResource(R.string.fileops_action_rename), onClick = onRename))
        add(SelectionAction(Icons.Rounded.DriveFileMove, stringResource(R.string.fileops_action_move), onClick = onMove))
        add(SelectionAction(Icons.Rounded.DeleteOutline, stringResource(R.string.fileops_action_delete), destructive = true, onClick = onDelete))
    }
    SelectionBar(count = n, onClose = { selection.clear() }, actions = actions, modifier = modifier)
}

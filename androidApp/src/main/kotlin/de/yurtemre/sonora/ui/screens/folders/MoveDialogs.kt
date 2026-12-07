package de.yurtemre.sonora.ui.screens.folders

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.fileops.MoveProblem
import de.yurtemre.sonora.shared.fileops.MoveResult
import de.yurtemre.sonora.shared.library.FolderBrowser
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.SelectionState
import de.yurtemre.sonora.ui.theme.SleeveColors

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
    var current by remember { mutableStateOf(if (FolderBrowser.isInside(start, root)) FolderBrowser.normalize(start) else root) }
    val folders = remember(songs, current) { FolderBrowser.listing(songs, current).folders }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.fileops_move_title)) },
        text = {
            LazyColumn {
                item(key = "here") {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (current != root) {
                            IconButton(onClick = { current = FolderBrowser.parentOf(current) }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.fileops_move_up))
                            }
                        }
                        Text(current, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (folders.isEmpty()) {
                    item(key = "none") { Text(stringResource(R.string.fileops_move_no_subfolders), style = MaterialTheme.typography.bodyMedium) }
                }
                items(folders, key = { it.path }) { folder ->
                    ListItem(
                        headlineContent = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingContent = { Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable { current = folder.path },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onChoose(current) }) { Text(stringResource(R.string.fileops_move_here)) } },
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
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { selection.clear() }) { Icon(Icons.Rounded.Close, stringResource(R.string.selection_close)) }
            Text(
                pluralStringResource(R.plurals.selection_count, n, n),
                color = SleeveColors.Ink,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .background(SleeveColors.Label, MaterialTheme.shapes.small)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onSelectAll) { Icon(Icons.Rounded.SelectAll, stringResource(R.string.selection_select_all)) }
            if (n == 1) IconButton(onClick = onRename) { Icon(Icons.Rounded.Edit, stringResource(R.string.fileops_action_rename)) }
            IconButton(onClick = onMove) { Icon(Icons.Rounded.DriveFileMove, stringResource(R.string.fileops_action_move)) }
            IconButton(onClick = onDelete) {
                Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.fileops_action_delete), tint = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.width(4.dp))
        }
    }
}

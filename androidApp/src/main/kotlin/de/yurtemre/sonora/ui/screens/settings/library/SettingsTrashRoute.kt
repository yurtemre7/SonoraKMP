package de.yurtemre.sonora.ui.screens.settings.library

import android.text.format.Formatter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import de.yurtemre.sonora.R
import de.yurtemre.sonora.files.FileService
import de.yurtemre.sonora.permissions.StorageAccessRationale
import de.yurtemre.sonora.permissions.rememberStorageAccess
import de.yurtemre.sonora.shared.fileops.FileNaming
import de.yurtemre.sonora.shared.fileops.RestoreResult
import de.yurtemre.sonora.shared.fileops.TrashEntry
import de.yurtemre.sonora.shared.fileops.TrashPolicy
import de.yurtemre.sonora.shared.queue.isEmpty
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.components.ScreenExplainer
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * Settings › Cleanup and files › Recently deleted: songs deleted from Folders wait in the app trash for 30 days. Each row can be
 * restored (needs file access, asked with the rationale) or deleted for good; items past 30 days are removed when the
 * list opens.
 */
@Composable
fun SettingsTrashRoute(onBack: () -> Unit) {
    val files: FileService = koinInject()
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var entries by remember { mutableStateOf<List<TrashEntry>?>(null) }
    var confirmDelete by remember { mutableStateOf<TrashEntry?>(null) }
    var confirmAll by remember { mutableStateOf(false) }
    val access = rememberStorageAccess(onResult = { granted ->
        if (!granted) scope.launch { snackbar.showSnackbar(resources.getString(R.string.storage_access_denied)) }
    })

    fun message(text: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(text)
        }
    }

    fun restore(entry: TrashEntry) {
        if (!access.granted) {
            message(resources.getString(R.string.fileops_trash_needs_access))
            access.request()
            return
        }
        scope.launch {
            val text = when (val r = files.restore(entry)) {
                is RestoreResult.Done ->
                    if (r.oldToNew.any { (old, new) -> old != new }) R.string.fileops_trash_restored_renamed else R.string.fileops_trash_restored
                RestoreResult.Missing, RestoreResult.Failed -> R.string.fileops_trash_restore_failed
            }
            message(resources.getString(text))
            entries = files.trashed()
        }
    }

    LaunchedEffect(Unit) { entries = files.trashed() }
    StorageAccessRationale(access)
    confirmDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.fileops_trash_delete_now_title)) },
            text = { Text(stringResource(R.string.fileops_trash_delete_now_body, entry.title)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    scope.launch { files.deleteForever(entry); entries = files.trashed() }
                }) { Text(stringResource(R.string.fileops_trash_delete_now), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (confirmAll) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text(stringResource(R.string.fileops_trash_delete_now_title)) },
            text = { Text(stringResource(R.string.fileops_trash_delete_all_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmAll = false
                    scope.launch { files.emptyTrash(); entries = files.trashed() }
                }) { Text(stringResource(R.string.fileops_trash_delete_all), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    val list = entries
    val now = System.currentTimeMillis()
    SettingsScaffold(stringResource(R.string.fileops_trash_title), onBack, snackbar) {
        if (list == null) return@SettingsScaffold
        if (list.isEmpty()) {
            item(key = "empty") {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Rounded.RestoreFromTrash,
                        title = stringResource(R.string.fileops_trash_empty_title),
                        subtitle = stringResource(R.string.fileops_trash_empty_subtitle),
                    )
                }
            }
            return@SettingsScaffold
        }
        item(key = "explainer") { ScreenExplainer(stringResource(R.string.fileops_trash_explainer)) }
        settingsGroup("trashed") {
            list.forEach { entry ->
                row(entry.id) {
                    val folder = FileNaming.fileName(FileNaming.parent(entry.audioPath))
                    val days = pluralStringResource(R.plurals.fileops_trash_days_left, TrashPolicy.daysLeft(entry, now), TrashPolicy.daysLeft(entry, now))
                    SettingsRow(
                        title = entry.title,
                        subtitle = "$folder · $days · ${Formatter.formatShortFileSize(context, entry.sizeBytes)}",
                        icon = Icons.Rounded.MusicNote,
                        trailing = {
                            IconButton(onClick = { restore(entry) }) {
                                Icon(Icons.Rounded.RestoreFromTrash, stringResource(R.string.fileops_trash_restore_song, entry.title))
                            }
                            IconButton(onClick = { confirmDelete = entry }) {
                                Icon(Icons.Rounded.DeleteForever, stringResource(R.string.fileops_trash_delete_song, entry.title), tint = MaterialTheme.colorScheme.error)
                            }
                        },
                    )
                }
            }
        }
        settingsGroup("delete_group") {
            row("delete_all") {
                SettingsRow(
                    title = stringResource(R.string.fileops_trash_delete_all),
                    icon = Icons.Rounded.DeleteForever,
                    onClick = { confirmAll = true },
                )
            }
        }
    }
}

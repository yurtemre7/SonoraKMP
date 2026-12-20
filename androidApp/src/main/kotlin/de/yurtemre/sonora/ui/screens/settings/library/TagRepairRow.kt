package de.yurtemre.sonora.ui.screens.settings.library

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Healing
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.platform.TagFileAccess
import de.yurtemre.sonora.platform.rememberWriteGrant
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import kotlinx.coroutines.launch

/**
 * "N files need repair" (D-118): interrupted tag writes that start-up recovery would not settle by itself (old, changed
 * since, or a restore that needs a write grant). The owner picks: restore the originals (after the system write
 * prompt where needed) or keep the files as they are. Hidden while there is nothing to repair.
 */
@Composable
fun TagRepairRow(snackbar: SnackbarHostState) {
    val repairs by TagFileAccess.repairs.collectAsStateWithLifecycle()
    if (repairs.isEmpty()) return
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    var open by rememberSaveable { mutableStateOf(false) }
    var busy by rememberSaveable { mutableStateOf(false) }

    fun restore() {
        val items = TagFileAccess.repairs.value
        scope.launch {
            val done = TagFileAccess.restoreRepairs(context, items)
            busy = false
            open = false
            val failed = items.size - done
            snackbar.showSnackbar(
                if (failed > 0) res.getQuantityString(R.plurals.tag_repair_failed, failed, failed)
                else res.getQuantityString(R.plurals.tag_repair_restored, done, done),
            )
        }
    }
    val grant = rememberWriteGrant(
        onGranted = ::restore,
        onDenied = {
            busy = false
            scope.launch { snackbar.showSnackbar(res.getString(R.string.tag_repair_denied)) }
        },
        // The system could not build a prompt: try anyway; files that still need the grant stay listed.
        onError = ::restore,
    )

    SettingsRow(
        title = pluralStringResource(R.plurals.tag_repair_title, repairs.size, repairs.size),
        icon = Icons.Rounded.Healing,
        subtitle = stringResource(R.string.tag_repair_sub),
        onClick = { open = true },
    )
    if (open) {
        AlertDialog(
            onDismissRequest = { if (!busy) open = false },
            title = { Text(pluralStringResource(R.plurals.tag_repair_title, repairs.size, repairs.size)) },
            text = {
                Column {
                    Text(stringResource(R.string.tag_repair_body))
                    Spacer(Modifier.height(8.dp))
                    repairs.take(MAX_LISTED).forEach { item ->
                        Text(
                            item.entry.path.substringAfterLast('/'),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    grant.request(repairs.map { Uri.parse(it.entry.uri) })
                }) { Text(stringResource(R.string.tag_repair_restore)) }
            },
            dismissButton = {
                Column {
                    TextButton(enabled = !busy, onClick = {
                        val items = repairs
                        busy = true
                        scope.launch {
                            TagFileAccess.keepRepairs(context, items)
                            busy = false
                            open = false
                        }
                    }) { Text(stringResource(R.string.tag_repair_keep)) }
                    TextButton(enabled = !busy, onClick = { open = false }) { Text(stringResource(R.string.tag_repair_later)) }
                }
            },
        )
    }
}

private const val MAX_LISTED = 6

package de.yurtemre.sonora.ui.screens.settings.library

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.remember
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
import de.yurtemre.sonora.shared.fileops.RepairItem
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
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    // The entries the dialog shows, fixed when it opens: only these are ever restored or kept.
    var shown by remember { mutableStateOf<List<RepairItem>?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun finish(message: String?) {
        busy = false
        shown = null
        if (message != null) scope.launch { snackbar.showSnackbar(message) }
    }

    fun restore() {
        val items = shown ?: return
        scope.launch {
            val r = TagFileAccess.restoreRepairs(context, items)
            finish(
                when {
                    r.changed > 0 -> res.getQuantityString(R.plurals.tag_repair_changed, r.changed, r.changed)
                    r.failed > 0 -> res.getQuantityString(R.plurals.tag_repair_failed, r.failed, r.failed)
                    else -> res.getQuantityString(R.plurals.tag_repair_restored, r.restored, r.restored)
                },
            )
        }
    }
    val grant = rememberWriteGrant(
        onGranted = ::restore,
        onDenied = { finish(res.getString(R.string.tag_repair_denied)) },
        // No grant, no restore: the files stay listed.
        onError = { finish(res.getString(R.string.tag_repair_grant_error)) },
    )

    if (repairs.isEmpty() && shown == null) return
    SettingsRow(
        title = pluralStringResource(R.plurals.tag_repair_title, repairs.size, repairs.size),
        icon = Icons.Rounded.Healing,
        subtitle = stringResource(R.string.tag_repair_sub),
        onClick = { if (repairs.isNotEmpty()) shown = repairs },
    )
    val items = shown ?: return
    AlertDialog(
        onDismissRequest = { if (!busy) shown = null },
        title = { Text(pluralStringResource(R.plurals.tag_repair_title, items.size, items.size)) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.tag_repair_body))
                Spacer(Modifier.height(8.dp))
                // Every file the buttons act on is listed.
                items.forEach { item ->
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
                grant.request(items.map { Uri.parse(it.entry.uri) })
            }) { Text(stringResource(R.string.tag_repair_restore)) }
        },
        dismissButton = {
            Column {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        TagFileAccess.keepRepairs(context, items)
                        finish(null)
                    }
                }) { Text(stringResource(R.string.tag_repair_keep)) }
                TextButton(enabled = !busy, onClick = { shown = null }) { Text(stringResource(R.string.tag_repair_later)) }
            }
        },
    )
}

package de.yurtemre.sonora.ui.screens.settings.library

import android.os.Build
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
import de.yurtemre.sonora.permissions.TagAccessDialogs
import de.yurtemre.sonora.permissions.TagAccessFixer
import de.yurtemre.sonora.permissions.rememberTagAccessFixer
import de.yurtemre.sonora.shared.fileops.RepairItem
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import kotlinx.coroutines.launch

/**
 * "N files need repair" (D-118): interrupted tag writes that start-up recovery would not settle by itself (old, changed
 * since, or a restore that needs a write grant). The owner picks: restore the originals (All files access first,
 * D-121; the system write prompt only without it) or keep the files as they are. Draws nothing without repairs; [onOpenChange]
 * tells the page to keep the row while its dialog is up.
 */
@Composable
fun TagRepairRow(snackbar: SnackbarHostState, onOpenChange: (Boolean) -> Unit = {}) {
    val repairs by TagFileAccess.repairs.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    // The entries the dialog shows, fixed when it opens: only these are ever restored or kept.
    var shown by remember { mutableStateOf<List<RepairItem>?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun show(items: List<RepairItem>?) {
        shown = items
        onOpenChange(items != null)
    }

    fun finish(message: String?) {
        busy = false
        show(null)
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
    // D-121: with All files access a restore needs no prompt; without it, the system write prompt is the fallback.
    var pendingRestore by remember { mutableStateOf(false) }
    val fixerRef = remember { arrayOfNulls<TagAccessFixer>(1) }
    fun proceed() {
        val items = shown ?: return
        val uris = TagFileAccess.repairGrantUris(context, items)
        if (uris.isEmpty()) restore() else fixerRef[0]?.requestMediaWrite(uris)
    }
    val fixer = rememberTagAccessFixer(
        onChanged = { if (pendingRestore) { pendingRestore = false; proceed() } },
        onMediaGranted = ::restore,
        onMediaDenied = { finish(res.getString(R.string.tag_repair_denied)) },
        // No grant, no restore: the files stay listed.
        onMediaError = { finish(res.getString(R.string.tag_repair_grant_error)) },
    )
    fixerRef[0] = fixer
    // Turning All files access down still restores, through the per-file prompt.
    TagAccessDialogs(fixer, onDeclined = { if (pendingRestore) { pendingRestore = false; proceed() } })

    if (repairs.isEmpty() && shown == null) return
    SettingsRow(
        title = pluralStringResource(R.plurals.tag_repair_title, repairs.size, repairs.size),
        icon = Icons.Rounded.Healing,
        subtitle = stringResource(R.string.tag_repair_sub),
        onClick = { if (repairs.isNotEmpty()) show(repairs) },
    )
    val items = shown ?: return
    AlertDialog(
        onDismissRequest = { if (!busy) show(null) },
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
                if (Build.VERSION.SDK_INT >= 30 && !fixer.fileAccessGranted) {
                    pendingRestore = true
                    fixer.requestFileAccess()
                } else {
                    proceed()
                }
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
                TextButton(enabled = !busy, onClick = { show(null) }) { Text(stringResource(R.string.tag_repair_later)) }
            }
        },
    )
}

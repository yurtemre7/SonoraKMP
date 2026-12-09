package de.yurtemre.sonora.ui.screens.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.DuplicatePicker
import de.yurtemre.sonora.shared.library.LedgerFinding
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.format.DurationFormat
import de.yurtemre.sonora.ui.format.fileSizeText
import java.util.Locale

/**
 * Bottom sheet for resolving a duplicate finding: shows all copies ranked best-quality first, pre-selects the
 * lower-quality copies for deletion, and lets the user confirm moving selected copies to Recently deleted.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicateResolveSheet(
    finding: LedgerFinding,
    onDelete: (List<Song>) -> Unit,
    onDismiss: () -> Unit,
) {
    val ordered = remember(finding.songs) { DuplicatePicker.sortedBestFirst(finding.songs) }
    val recommendedId = remember(ordered) { ordered.firstOrNull()?.id }
    var selectedIds by remember(finding.key, finding.songs) {
        mutableStateOf(DuplicatePicker.defaultDeleteIds(finding.songs))
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = finding.subject,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (finding.artist.isNotBlank()) {
                    Text(
                        text = finding.artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = stringResource(R.string.duplicates_sheet_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
            ) {
                for (song in ordered) {
                    val checked = song.id in selectedIds
                    DuplicateCopyRow(
                        song = song,
                        checked = checked,
                        isRecommended = song.id == recommendedId,
                        onToggle = {
                            selectedIds = if (checked) selectedIds - song.id else selectedIds + song.id
                        },
                    )
                }
            }

            if (ordered.isNotEmpty() && selectedIds.size == ordered.size) {
                Text(
                    text = stringResource(R.string.duplicates_all_selected_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }

            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.duplicates_cancel))
                }
                Button(
                    onClick = {
                        val toDelete = ordered.filter { it.id in selectedIds }
                        onDelete(toDelete)
                        onDismiss()
                    },
                    enabled = selectedIds.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.duplicates_delete_action, selectedIds.size))
                }
            }
        }
    }
}

@Composable
private fun DuplicateCopyRow(
    song: Song,
    checked: Boolean,
    isRecommended: Boolean,
    onToggle: () -> Unit,
) {
    val filename = song.filePath.substringAfterLast('/')
    val parentFolder = shortParentPath(song.filePath)
    val format = song.format?.takeIf { it.isNotBlank() }
        ?: filename.substringAfterLast('.', "").takeIf { it.isNotBlank() }
    val kbps = song.bitrate?.takeIf { it > 0 }?.let { if (it >= 10_000) it / 1000 else it }
    val size = song.fileSize?.takeIf { it > 0L }?.let { fileSizeText(it) }
    val duration = song.durationMs.takeIf { it > 0L }?.let { DurationFormat.clockMs(it) }
    val techLine = buildList {
        format?.let { add(it.uppercase(Locale.ROOT)) }
        kbps?.let { add(stringResource(R.string.sheets_info_bitrate_value, it)) }
        size?.let { add(it) }
        duration?.let { add(it) }
    }.joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = filename,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isRecommended) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.duplicates_best_quality),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            if (parentFolder.isNotEmpty()) {
                Text(
                    text = parentFolder,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (techLine.isNotEmpty()) {
                Text(
                    text = techLine,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun shortParentPath(filePath: String): String {
    val normalized = filePath.replace('\\', '/')
    val dir = normalized.substringBeforeLast('/', "")
    if (dir.isEmpty()) return ""
    val stripped = dir
        .removePrefix("/storage/emulated/0/")
        .removePrefix("/storage/emulated/0")
        .removePrefix("/sdcard/")
        .removePrefix("/sdcard")
        .trimStart('/')
    val parts = stripped.split('/').filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> dir
        parts.size <= 3 -> parts.joinToString("/")
        else -> "…/${parts.takeLast(2).joinToString("/")}"
    }
}

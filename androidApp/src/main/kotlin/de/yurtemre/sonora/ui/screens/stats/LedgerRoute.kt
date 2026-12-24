package de.yurtemre.sonora.ui.screens.stats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.files.FileService
import de.yurtemre.sonora.permissions.StorageAccessRationale
import de.yurtemre.sonora.permissions.rememberStorageAccess
import de.yurtemre.sonora.shared.fileops.DeleteResult
import de.yurtemre.sonora.shared.fileops.Refusal
import de.yurtemre.sonora.shared.fileops.RestoreResult
import de.yurtemre.sonora.shared.fileops.TrashEntry
import de.yurtemre.sonora.shared.library.DuplicatePicker
import de.yurtemre.sonora.shared.library.LedgerFinding
import de.yurtemre.sonora.shared.library.LedgerKind
import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.format.DurationFormat
import de.yurtemre.sonora.ui.format.fileSizeText
import de.yurtemre.sonora.ui.components.SectionHeader
import de.yurtemre.sonora.ui.navigation.SettingsAlbumLookup
import de.yurtemre.sonora.ui.navigation.SettingsCueSuggestions
import de.yurtemre.sonora.ui.screens.settings.library.CueSuggestionsRow
import de.yurtemre.sonora.ui.navigation.albumKeyOf
import de.yurtemre.sonora.ui.screens.folders.deleteFailureMessage
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import java.util.Locale
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

private val LedgerKind.title: Int get() = when (this) {
    LedgerKind.Duplicates -> R.string.ledger_dup_title
    LedgerKind.SplitAlbums -> R.string.ledger_split_title
    LedgerKind.TrackGaps -> R.string.ledger_gap_title
    LedgerKind.MissingArtwork -> R.string.ledger_art_title
    LedgerKind.LowBitrate -> R.string.ledger_bitrate_title
    LedgerKind.NoReplayGain -> R.string.ledger_rg_title
}

private val LedgerKind.hint: Int get() = when (this) {
    LedgerKind.Duplicates -> R.string.ledger_dup_hint
    LedgerKind.SplitAlbums -> R.string.ledger_split_hint
    LedgerKind.TrackGaps -> R.string.ledger_gap_hint
    LedgerKind.MissingArtwork -> R.string.ledger_art_hint
    LedgerKind.LowBitrate -> R.string.ledger_bitrate_hint
    LedgerKind.NoReplayGain -> R.string.ledger_rg_hint
}

/**
 * Collector's ledger: a library health report. Each finding offers Show (opens the song's album) and
 * Ignore (remembered per device in settings); duplicate findings also offer deleting redundant copies to Recently
 * deleted. The scan runs only while this screen is open.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LedgerRoute(
    onBack: () -> Unit,
    onNavigate: (NavKey) -> Unit = {},
    initialExpanded: String? = null,
) {
    val library: LibraryRepository = koinInject()
    val settings: SettingsRepository = koinInject()
    val files: FileService = koinInject()
    val vm = viewModel { LedgerViewModel(library, settings) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    // Expanded sections as a comma separated list of kind keys, so it survives rotation.
    var expandedRaw by rememberSaveable(initialExpanded) { mutableStateOf(initialExpanded.orEmpty()) }
    val expanded = expandedRaw.split(',').filter { it.isNotEmpty() }.toSet()
    var resolving by remember { mutableStateOf<LedgerFinding?>(null) }
    // Bulk duplicate selection across all groups, as a comma separated id list so it survives rotation.
    var selectingDupes by rememberSaveable { mutableStateOf(false) }
    var dupeSelectionRaw by rememberSaveable { mutableStateOf("") }
    val dupeFindings = ui.report?.of(LedgerKind.Duplicates).orEmpty()
    val dupeGroups = remember(dupeFindings) { dupeFindings.map { it.songs } }
    val dupeSelection = dupeSelectionRaw.split(',').mapNotNull { it.toLongOrNull() }.toSet()
        .intersect(dupeGroups.flatMap { g -> g.map { it.id } }.toSet())
    val selectedDupeSongs = dupeFindings.flatMap { it.songs }.filter { it.id in dupeSelection }
    fun setDupeSelection(ids: Set<Long>) { dupeSelectionRaw = ids.joinToString(",") }
    fun exitDupeSelection() {
        selectingDupes = false
        setDupeSelection(emptySet())
    }
    // Nothing left to select (e.g. the delete landed): leave selection mode on its own.
    LaunchedEffect(selectingDupes, ui.report, dupeFindings.isEmpty()) {
        if (selectingDupes && ui.report != null && dupeFindings.isEmpty()) exitDupeSelection()
    }
    val ignoredMsg = stringResource(R.string.ledger_ignored_done)
    val access = rememberStorageAccess(onResult = { granted ->
        if (!granted) scope.launch { snackbar.showSnackbar(resources.getString(R.string.storage_access_denied)) }
    })

    fun showMessage(text: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(text)
        }
    }

    fun undoDelete(entries: List<TrashEntry>) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message = resources.getQuantityString(R.plurals.fileops_deleted, entries.size, entries.size),
                actionLabel = resources.getString(R.string.fileops_undo),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                var failed = false
                // Leaving the screen must not stop halfway through the songs.
                withContext(NonCancellable) { entries.forEach { if (files.restore(it) !is RestoreResult.Done) failed = true } }
                showMessage(resources.getString(if (failed) R.string.fileops_trash_restore_failed else R.string.fileops_trash_restored))
            }
        }
    }

    fun runDelete(list: List<Song>) {
        if (list.isEmpty()) return
        scope.launch {
            val result = files.delete(list)
            val entries = when (result) {
                is DeleteResult.Done -> result.entries
                is DeleteResult.Partial -> result.entries
                is DeleteResult.Refused -> emptyList()
            }
            when {
                entries.isNotEmpty() -> undoDelete(entries)
                result is DeleteResult.Refused && result.reason == Refusal.NoAccess -> access.request()
                else -> deleteFailureMessage(result, resources)?.let(::showMessage)
            }
        }
    }

    SettingsScaffold(
        stringResource(R.string.ledger_title), onBack, snackbar,
        bottomBar = {
            if (selectingDupes) {
                Surface(tonalElevation = 3.dp) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            stringResource(R.string.selected_count, selectedDupeSongs.size),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = ::exitDupeSelection) {
                            Text(stringResource(R.string.duplicates_cancel))
                        }
                        Button(
                            onClick = {
                                runDelete(selectedDupeSongs)
                                exitDupeSelection()
                            },
                            enabled = selectedDupeSongs.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                        ) {
                            Text(stringResource(R.string.duplicates_delete_action, selectedDupeSongs.size))
                        }
                    }
                }
            }
        },
    ) {
        val report = ui.report
        when {
            report == null -> item(key = "loading") {
                Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                    LoadingIndicator()
                }
            }
            report.songCount == 0 -> item(key = "empty") {
                EmptyState(
                    icon = Icons.Rounded.FactCheck,
                    title = stringResource(R.string.ledger_empty_title),
                    subtitle = stringResource(R.string.ledger_empty_subtitle),
                    modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                )
            }
            else -> {
                item(key = "lyrics") {
                    SettingsRow(
                        title = stringResource(R.string.ledger_lyrics_title),
                        subtitle = stringResource(R.string.ledger_lyrics_value, report.lyricsPercent, report.lyricsCount, report.songCount),
                        icon = Icons.Rounded.FactCheck,
                    )
                }
                // Second entry to the batch album lookup (D-118): it fixes missing years, covers and album artists.
                item(key = "album_lookup") {
                    SettingsRow(
                        title = stringResource(R.string.album_batch_title),
                        subtitle = stringResource(R.string.album_batch_settings_sub),
                        icon = Icons.Rounded.Album,
                        chevron = true,
                        onClick = { onNavigate(SettingsAlbumLookup) },
                    )
                }
                // Suggested cue points (D-122): intros skipped at the same spot, reviewed with a before/after preview.
                item(key = "cue_suggestions") { CueSuggestionsRow(onOpen = { onNavigate(SettingsCueSuggestions) }) }
                if (report.computedGainCount > 0) item(key = "computed_gain") {
                    SettingsRow(
                        title = stringResource(R.string.ledger_computed_title),
                        subtitle = pluralStringResource(R.plurals.ledger_computed_value, report.computedGainCount, report.computedGainCount),
                        icon = Icons.Rounded.FactCheck,
                    )
                }
                if (report.total == 0) item(key = "clean") {
                    EmptyState(
                        icon = Icons.Rounded.FactCheck,
                        title = stringResource(R.string.ledger_clean_title),
                        subtitle = stringResource(R.string.ledger_clean_subtitle),
                        modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                    )
                }
                for (kind in LedgerKind.entries) {
                    val findings = report.of(kind)
                    if (findings.isEmpty()) continue
                    val open = kind.key in expanded
                    item(key = "section_${kind.key}", contentType = "section") {
                        val stateDesc = stringResource(
                            if (open) R.string.ledger_section_expanded else R.string.ledger_section_collapsed,
                        )
                        Column(
                            Modifier.fillMaxWidth()
                                .semantics { stateDescription = stateDesc }
                                .clickable(role = Role.Button) {
                                    val next = if (open) expanded - kind.key else expanded + kind.key
                                    expandedRaw = next.joinToString(",")
                                }
                                .padding(top = 8.dp),
                        ) {
                            Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                SectionHeader(stringResource(kind.title), Modifier.weight(1f), count = findings.size)
                                Icon(
                                    if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                stringResource(kind.hint),
                                Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (open && kind == LedgerKind.Duplicates) {
                        item(key = "dupes_bulk_actions", contentType = "dupes_actions") {
                            if (!selectingDupes) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    TextButton(onClick = {
                                        setDupeSelection(DuplicatePicker.bulkDefaultDeleteIds(dupeGroups))
                                        selectingDupes = true
                                    }) {
                                        Text(stringResource(R.string.duplicates_select_candidates))
                                    }
                                }
                            } else {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                                    Text(
                                        stringResource(R.string.duplicates_bulk_note),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                    ) {
                                        TextButton(onClick = {
                                            setDupeSelection(DuplicatePicker.bulkDefaultDeleteIds(dupeGroups))
                                        }) {
                                            Text(stringResource(R.string.duplicates_select_lower_quality))
                                        }
                                        TextButton(
                                            onClick = { setDupeSelection(emptySet()) },
                                            enabled = dupeSelection.isNotEmpty(),
                                        ) {
                                            Text(stringResource(R.string.duplicates_clear_selection))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (open && kind == LedgerKind.Duplicates && selectingDupes) {
                        for (f in findings) {
                            item(key = "dupes_group_${f.key}", contentType = "dupes_group") {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                                    Text(
                                        f.subject,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        pluralStringResource(R.plurals.ledger_dup_sub, f.songs.size, f.artist, f.songs.size),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            val ordered = DuplicatePicker.sortedBestFirst(f.songs)
                            val recommendedId = ordered.firstOrNull()?.id
                            items(ordered, key = { "dupes_copy_${f.key}_${it.id}" }, contentType = { "dupes_copy" }) { song ->
                                BulkDuplicateCopyRow(
                                    song = song,
                                    checked = song.id in dupeSelection,
                                    isRecommended = song.id == recommendedId,
                                    isLastKept = DuplicatePicker.isLastKeptCopy(f.songs, dupeSelection, song.id),
                                    onToggle = {
                                        setDupeSelection(
                                            DuplicatePicker.toggleBulkSelection(dupeGroups, dupeSelection, song.id),
                                        )
                                    },
                                )
                            }
                        }
                    } else if (open) items(findings, key = { "f_${it.key}" }, contentType = { "finding" }) { f ->
                        FindingRow(
                            f,
                            onShow = { f.songs.firstOrNull()?.let { onNavigate(albumKeyOf(it)) } },
                            onIgnore = {
                                vm.ignore(f.key)
                                showMessage(ignoredMsg)
                            },
                            onResolve = if (f.kind == LedgerKind.Duplicates) { { resolving = f } } else null,
                        )
                    }
                }
                if (report.ignoredCount > 0) item(key = "restore") {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            pluralStringResource(R.plurals.ledger_ignored_count, report.ignoredCount, report.ignoredCount),
                            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = vm::restoreIgnored) { Text(stringResource(R.string.ledger_restore)) }
                    }
                }
            }
        }
    }

    StorageAccessRationale(access)
    resolving?.let { finding ->
        DuplicateResolveSheet(
            finding = finding,
            onDelete = ::runDelete,
            onIgnore = {
                vm.ignore(finding.key)
                showMessage(ignoredMsg)
                resolving = null
            },
            onDismiss = { resolving = null },
        )
    }
}

@Composable
private fun FindingRow(
    f: LedgerFinding,
    onShow: () -> Unit,
    onIgnore: () -> Unit,
    onResolve: (() -> Unit)? = null,
) {
    val subtitle = when (f.kind) {
        LedgerKind.Duplicates ->
            pluralStringResource(R.plurals.ledger_dup_sub, f.songs.size, f.artist, f.songs.size)
        LedgerKind.SplitAlbums -> stringResource(
            if (f.byFolder) R.string.ledger_split_sub_folders else R.string.ledger_split_sub_artists,
            f.details.joinToString(", "),
        )
        LedgerKind.TrackGaps -> stringResource(R.string.ledger_gap_sub, f.artist, f.details.joinToString(", "))
        LedgerKind.LowBitrate -> stringResource(R.string.ledger_bitrate_sub, f.artist, f.details.firstOrNull() ?: "")
        LedgerKind.MissingArtwork, LedgerKind.NoReplayGain -> f.artist
    }
    SettingsRow(
        title = f.subject,
        subtitle = subtitle,
        onClick = onResolve,
        trailing = {
            if (onResolve != null) {
                IconButton(onClick = onResolve) {
                    Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.duplicates_resolve_desc, f.subject))
                }
            }
            IconButton(onClick = onShow) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.ledger_show_desc, f.subject))
            }
            IconButton(onClick = onIgnore) {
                Icon(Icons.Rounded.VisibilityOff, stringResource(R.string.ledger_ignore_desc, f.subject))
            }
        },
    )
}

/**
 * One copy in bulk duplicate selection: filename, folder, and quality facts so synced copies can be told
 * apart, with a checkbox. The last kept copy of a group is disabled and badged, so a group can never be
 * selected away entirely.
 */
@Composable
private fun BulkDuplicateCopyRow(
    song: Song,
    checked: Boolean,
    isRecommended: Boolean,
    isLastKept: Boolean,
    onToggle: () -> Unit,
) {
    val filename = song.filePath.substringAfterLast('/')
    val parentFolder = shortParentPath(song.filePath)
    val album = song.album.trim().takeUnless(Placeholders::isUnknownAlbum)
    val format = song.format?.takeIf { it.isNotBlank() }
        ?: filename.substringAfterLast('.', "").takeIf { it.isNotBlank() }
    val kbps = song.bitrate?.takeIf { it > 0 }?.let { if (it >= 10_000) it / 1000 else it }
    val sampleRateText = song.sampleRate?.takeIf { it > 0 }?.let { hz ->
        val khz = if (hz % 1000 == 0) (hz / 1000).toString() else String.format(Locale.US, "%.1f", hz / 1000.0)
        stringResource(R.string.duplicates_sample_rate_khz, khz)
    }
    val size = song.fileSize?.takeIf { it > 0L }?.let { fileSizeText(it) }
    val duration = song.durationMs.takeIf { it > 0L }?.let { DurationFormat.clockMs(it) }
    val techLine = buildList {
        format?.let { add(it.uppercase(Locale.ROOT)) }
        kbps?.let { add(stringResource(R.string.sheets_info_bitrate_value, it)) }
        sampleRateText?.let { add(it) }
        size?.let { add(it) }
        duration?.let { add(it) }
    }.joinToString(" · ")
    val locationLine = buildList {
        album?.let { add(it) }
        if (parentFolder.isNotEmpty()) add(parentFolder)
    }.joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = !isLastKept,
                role = Role.Checkbox,
                onValueChange = { onToggle() },
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = !isLastKept)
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
                    fontWeight = if (isLastKept) FontWeight.Medium else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                val badge = when {
                    isRecommended -> R.string.duplicates_best_quality
                    isLastKept -> R.string.duplicates_kept_badge
                    else -> null
                }
                if (badge != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = stringResource(badge),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            if (locationLine.isNotEmpty()) {
                Text(
                    text = locationLine,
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

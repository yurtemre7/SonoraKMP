package de.yurtemre.sonora.ui.screens.stats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import de.yurtemre.sonora.shared.library.LedgerFinding
import de.yurtemre.sonora.shared.library.LedgerKind
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.components.SectionHeader
import de.yurtemre.sonora.ui.navigation.SettingsAlbumLookup
import de.yurtemre.sonora.ui.navigation.SettingsCueSuggestions
import de.yurtemre.sonora.ui.screens.settings.library.CueSuggestionsRow
import de.yurtemre.sonora.ui.navigation.albumKeyOf
import de.yurtemre.sonora.ui.screens.folders.deleteFailureMessage
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import kotlinx.coroutines.launch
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
                entries.forEach { if (files.restore(it) !is RestoreResult.Done) failed = true }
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

    SettingsScaffold(stringResource(R.string.ledger_title), onBack, snackbar) {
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
                    if (open) items(findings, key = { "f_${it.key}" }, contentType = { "finding" }) { f ->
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

package de.yurtemre.sonora.ui.screens.settings.library

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.files.FileFingerprint
import de.yurtemre.sonora.platform.TagFileAccess
import de.yurtemre.sonora.shared.library.CollectorsLedger
import de.yurtemre.sonora.shared.library.LedgerFinding
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.navigation.Ledger
import de.yurtemre.sonora.ui.navigation.LedgerDuplicates
import de.yurtemre.sonora.ui.navigation.SettingsAlbumLookup
import de.yurtemre.sonora.ui.navigation.SettingsCueSuggestions
import de.yurtemre.sonora.ui.navigation.SettingsFileAccess
import de.yurtemre.sonora.ui.navigation.SettingsTrash
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** Cleanup and files: the tools that find gaps in the collection, and how SonoraKMP reaches, repairs and restores files. */
@Composable
fun SettingsCleanupRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val repo: SettingsRepository = koinInject()
    val library: LibraryRepository = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val songs by library.allSongs.collectAsStateWithLifecycle(emptyList())
    val repairs by TagFileAccess.repairs.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    // The repair dialog stays up until it is answered, also when the last file is settled under it.
    var repairOpen by remember { mutableStateOf(false) }
    val duplicateFindings by produceState<List<LedgerFinding>?>(null, songs) {
        value = withContext(Dispatchers.IO) { CollectorsLedger.duplicates(songs, FileFingerprint.hashSameSizeCandidates(songs)) }
    }
    val duplicateGroups = remember(duplicateFindings, s.ledgerIgnored) { duplicateFindings?.count { it.key !in s.ledgerIgnored } }

    SettingsScaffold(stringResource(R.string.settings_hub_cleanup_title), onBack, snackbar) {
        settingsGroup("cleanup", { stringResource(R.string.settings_section_cleanup) }) {
            row("ledger") {
                SettingsRow(
                    stringResource(R.string.ledger_title), icon = Icons.Rounded.FactCheck,
                    subtitle = stringResource(R.string.ledger_settings_subtitle), chevron = true,
                    onClick = { onNavigate(Ledger) },
                )
            }
            row("duplicates") {
                SettingsRow(
                    stringResource(R.string.settings_duplicates_title), icon = Icons.Rounded.ContentCopy,
                    subtitle = when (duplicateGroups) {
                        null -> null
                        0 -> stringResource(R.string.settings_duplicates_none)
                        else -> pluralStringResource(R.plurals.settings_duplicates_count, duplicateGroups, duplicateGroups)
                    },
                    chevron = true,
                    onClick = { onNavigate(LedgerDuplicates) },
                )
            }
            // Batch album lookup (D-118): its own page with Start / Stop, progress and the review list.
            row("album_lookup") {
                SettingsRow(
                    stringResource(R.string.album_batch_title), icon = Icons.Rounded.Album,
                    subtitle = stringResource(R.string.album_batch_settings_sub), chevron = true,
                    onClick = { onNavigate(SettingsAlbumLookup) },
                )
            }
            // D-122: every skip-based start suggestion in one list, with a before/after preview.
            row("cue_suggestions") { CueSuggestionsRow(onOpen = { onNavigate(SettingsCueSuggestions) }) }
        }
        settingsGroup("files", { stringResource(R.string.settings_library_files_header) }) {
            if (repairs.isNotEmpty() || repairOpen) row("tag_repair") { TagRepairRow(snackbar, onOpenChange = { repairOpen = it }) }
            // Recently deleted: songs deleted from Folders wait here for 30 days (restore or delete for good).
            row("trash") {
                SettingsRow(
                    stringResource(R.string.fileops_trash_title), icon = Icons.Rounded.RestoreFromTrash,
                    subtitle = stringResource(R.string.fileops_trash_subtitle), chevron = true,
                    onClick = { onNavigate(SettingsTrash) },
                )
            }
            // D-121: All files access is how tags are written; its state, a grant button and the diagnostics page.
            row("all_files_access") { FileAccessRow() }
            row("file_access_diag") {
                SettingsRow(
                    stringResource(R.string.settings_file_diag_title), icon = Icons.Rounded.BugReport,
                    subtitle = stringResource(R.string.settings_file_diag_sub), chevron = true,
                    onClick = { onNavigate(SettingsFileAccess) },
                )
            }
        }
    }
}

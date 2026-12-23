package de.yurtemre.sonora.ui.screens.settings.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBox
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.files.FileFingerprint
import de.yurtemre.sonora.permissions.FolderPicker
import de.yurtemre.sonora.shared.library.CollectorsLedger
import de.yurtemre.sonora.shared.library.LedgerFinding
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.net.allowsOnline
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.SyncOutcome
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.navigation.Ledger
import de.yurtemre.sonora.ui.navigation.LedgerDuplicates
import de.yurtemre.sonora.ui.navigation.SettingsAlbumLookup
import de.yurtemre.sonora.ui.navigation.SettingsCueSuggestions
import de.yurtemre.sonora.ui.navigation.SettingsFormatting
import de.yurtemre.sonora.ui.navigation.SettingsOnline
import de.yurtemre.sonora.ui.navigation.SettingsFileAccess
import de.yurtemre.sonora.ui.navigation.SettingsTrash
import de.yurtemre.sonora.ui.navigation.Stats
import de.yurtemre.sonora.shared.platform.TreeUriPaths
import de.yurtemre.sonora.ui.screens.settings.ChoiceRow
import de.yurtemre.sonora.ui.screens.settings.LibrarySyncCard
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/**
 * Library page of the settings hub: music folder + sync (SET-01), title formatting (SET-03) and statistics.
 * Also holds the "Local artist images" switch (moved from Appearance).
 */
@Composable
fun SettingsLibraryRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val settingsRepository: SettingsRepository = koinInject()
    val libraryRepository: LibraryRepository = koinInject()
    val settings by settingsRepository.settings.collectAsStateWithLifecycle(AppSettings())
    val songs by libraryRepository.songs.collectAsStateWithLifecycle(emptyList())
    val repoSyncing by libraryRepository.isSyncing.collectAsStateWithLifecycle(false)
    val context = LocalContext.current
    val contextRes = LocalResources.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var localSyncing by remember { mutableStateOf(false) }
    val syncing = repoSyncing || localSyncing
    val duplicateFindings by produceState<List<LedgerFinding>?>(null, songs) {
        value = withContext(Dispatchers.IO) {
            val hashes = FileFingerprint.hashSameSizeCandidates(songs)
            CollectorsLedger.duplicates(songs, hashes)
        }
    }
    val duplicateGroups = remember(duplicateFindings, settings.ledgerIgnored) {
        duplicateFindings?.count { it.key !in settings.ledgerIgnored }
    }

    fun runSync() {
        if (localSyncing) return
        localSyncing = true
        scope.launch {
            val outcome = libraryRepository.sync()
            localSyncing = false
            val msg = when (outcome) {
                is SyncOutcome.Success -> {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    contextRes.getQuantityString(
                        R.plurals.settings_library_sync_done, outcome.songCount, outcome.songCount,
                        (outcome.durationMs / 100) / 10.0,
                    )
                }
                SyncOutcome.FolderMissing -> contextRes.getString(R.string.settings_library_sync_folder_missing)
                is SyncOutcome.Failed -> contextRes.getString(R.string.settings_library_sync_failed)
            }
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg)
        }
    }

    val treeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val picked = FolderPicker.persist(context, uri)
        if (picked == null) {
            scope.launch { snackbar.showSnackbar(contextRes.getString(R.string.settings_library_folder_invalid)) }
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            settingsRepository.setScanFolder(picked.path, picked.uri)
            runSync()
        }
    }

    // Exclusions apply on the next scan: changing one rescans right away so the library follows.
    val excludeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val path = TreeUriPaths.treeUriToPath(uri)
        if (path == null) {
            scope.launch { snackbar.showSnackbar(contextRes.getString(R.string.settings_library_folder_invalid)) }
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            settingsRepository.addExcludedFolder(path)
            runSync()
        }
    }

    var showDelimiterDialog by remember { mutableStateOf(false) }
    var showExceptionDialog by remember { mutableStateOf(false) }
    ArtistSplittingDialogs(
        showDelimiter = showDelimiterDialog, showException = showExceptionDialog,
        settings = settings, repo = settingsRepository, scope = scope,
        onDismiss = { showDelimiterDialog = false; showExceptionDialog = false },
    )

    SettingsScaffold(stringResource(R.string.settings_section_library), onBack, snackbar) {
        item(key = "library_card") {
            LibrarySyncCard(
                folderPath = settings.scanFolderPath,
                lastSyncMs = settings.lastSyncTimestampMs,
                songCount = songs.size,
                syncing = syncing,
                onChangeFolder = { treeLauncher.launch(null) },
                onSyncNow = ::runSync,
            )
        }
        settingsHeader("exclusions") { stringResource(R.string.settings_library_exclusions_header) }
        items(settings.excludedFolders.sorted(), key = { "excluded_$it" }) { path ->
            val name = path.trimEnd('/').substringAfterLast('/').ifEmpty { path }
            SettingsRow(
                title = name, subtitle = path, icon = Icons.Rounded.Folder,
                trailing = {
                    IconButton(onClick = {
                        scope.launch {
                            settingsRepository.removeExcludedFolder(path)
                            runSync()
                        }
                    }) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.settings_library_exclude_remove, name))
                    }
                },
            )
        }
        item(key = "exclude_add") {
            SettingsRow(
                stringResource(R.string.settings_library_exclude_folder), icon = Icons.Rounded.CreateNewFolder,
                subtitle = stringResource(R.string.settings_library_exclude_folder_sub),
                onClick = { excludeLauncher.launch(null) },
            )
        }
        item(key = "min_length") {
            ChoiceRow(
                title = stringResource(R.string.settings_library_min_length),
                options = AppSettings.MIN_TRACK_LENGTH_OPTIONS,
                selected = settings.minTrackLengthSeconds,
                label = { s ->
                    if (s == 0) stringResource(R.string.settings_library_min_length_off)
                    else stringResource(R.string.settings_library_min_length_seconds, s)
                },
                onSelect = { v ->
                    scope.launch {
                        settingsRepository.setMinTrackLengthSeconds(v)
                        runSync()
                    }
                },
                icon = Icons.Rounded.Timer,
                subtitle = stringResource(R.string.settings_library_min_length_sub),
            )
        }
        item(key = "nomedia") {
            SwitchRow(
                title = stringResource(R.string.settings_library_nomedia),
                checked = settings.honourNomedia,
                onCheckedChange = { v ->
                    scope.launch {
                        settingsRepository.setHonourNomedia(v)
                        runSync()
                    }
                },
                icon = Icons.Rounded.VisibilityOff,
                subtitle = stringResource(R.string.settings_library_nomedia_sub),
            )
        }
        item(key = "hidden_songs") {
            val hiddenPaths by settingsRepository.hiddenSongPaths.collectAsStateWithLifecycle(emptySet())
            var showHiddenDialog by remember { mutableStateOf(false) }
            SettingsRow(
                title = stringResource(R.string.settings_hidden_songs_title),
                subtitle = if (hiddenPaths.isEmpty()) stringResource(R.string.settings_hidden_songs_none)
                else pluralStringResource(R.plurals.settings_hidden_songs_count, hiddenPaths.size, hiddenPaths.size),
                icon = Icons.Rounded.VisibilityOff,
                onClick = { if (hiddenPaths.isNotEmpty()) showHiddenDialog = true },
            )
            if (showHiddenDialog && hiddenPaths.isNotEmpty()) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { showHiddenDialog = false },
                    title = { androidx.compose.material3.Text(stringResource(R.string.settings_hidden_songs_title)) },
                    text = {
                        androidx.compose.foundation.lazy.LazyColumn(
                            modifier = androidx.compose.ui.Modifier.heightIn(max = 320.dp),
                        ) {
                            items(hiddenPaths.sorted(), key = { it }) { path ->
                                androidx.compose.foundation.layout.Row(
                                    modifier = androidx.compose.ui.Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                ) {
                                    androidx.compose.material3.Text(
                                        text = path.substringAfterLast('/'),
                                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        modifier = androidx.compose.ui.Modifier.weight(1f),
                                    )
                                    androidx.compose.material3.TextButton(
                                        onClick = { scope.launch { settingsRepository.unhideSong(path) } },
                                    ) {
                                        androidx.compose.material3.Text(stringResource(R.string.settings_hidden_songs_unhide))
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        androidx.compose.material3.TextButton(
                            onClick = {
                                showHiddenDialog = false
                                scope.launch { settingsRepository.unhideAllSongs() }
                            },
                        ) {
                            androidx.compose.material3.Text(stringResource(R.string.settings_hidden_songs_unhide_all))
                        }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = { showHiddenDialog = false }) {
                            androidx.compose.material3.Text(stringResource(R.string.settings_hidden_songs_close))
                        }
                    },
                )
            }
        }

        artistSplittingSection(
            settings, settingsRepository, scope,
            onAddDelimiter = { showDelimiterDialog = true }, onAddException = { showExceptionDialog = true },
        )
        item(key = "formatting") {
            SettingsRow(
                stringResource(R.string.settings_formatting_title), icon = Icons.Rounded.Title,
                subtitle = stringResource(R.string.formatting_subtitle), chevron = true,
                onClick = { onNavigate(SettingsFormatting) },
            )
        }
        item(key = "local_images") {
            SwitchRow(
                stringResource(R.string.settings_local_artist_images), settings.preferLocalArtistImages,
                { v -> scope.launch { settingsRepository.setPreferLocalArtistImages(v) } },
                icon = Icons.Outlined.AccountBox,
                subtitle = stringResource(R.string.settings_local_artist_images_subtitle),
            )
        }

        settingsHeader("lyrics") { stringResource(R.string.settings_library_lyrics_header) }
        item(key = "batch_lyrics") {
            BatchLyricsRow(
                songs = songs,
                onlineLyricsAllowed = settings.allowsOnline(OnlineFeature.Lyrics),
                onOpenOnlineSettings = { onNavigate(SettingsOnline) },
            )
        }
        item(key = "hidden_lyrics") { HiddenLyricsRow(songs) }

        settingsHeader("cleanup") { stringResource(R.string.settings_library_cleanup_header) }
        item(key = "stats") {
            SettingsRow(
                title = stringResource(R.string.settings_stats_title),
                subtitle = stringResource(R.string.view_statistics_subtitle),
                icon = Icons.Outlined.Analytics,
                chevron = true,
                onClick = { onNavigate(Stats) },
            )
        }
        item(key = "ledger") {
            SettingsRow(
                title = stringResource(R.string.ledger_title),
                subtitle = stringResource(R.string.ledger_settings_subtitle),
                icon = Icons.Rounded.FactCheck,
                chevron = true,
                onClick = { onNavigate(Ledger) },
            )
        }
        item(key = "duplicates") {
            val count = duplicateGroups
            SettingsRow(
                title = stringResource(R.string.settings_duplicates_title),
                subtitle = when {
                    count == null -> null
                    count == 0 -> stringResource(R.string.settings_duplicates_none)
                    else -> pluralStringResource(R.plurals.settings_duplicates_count, count, count)
                },
                icon = Icons.Rounded.ContentCopy,
                chevron = true,
                onClick = { onNavigate(LedgerDuplicates) },
            )
        }
        // Batch album lookup (D-118): its own page with Start / Stop, progress and the review list.
        item(key = "album_lookup") {
            SettingsRow(
                stringResource(R.string.album_batch_title), icon = Icons.Rounded.Album,
                subtitle = stringResource(R.string.album_batch_settings_sub), chevron = true,
                onClick = { onNavigate(SettingsAlbumLookup) },
            )
        }
        // D-122: every skip-based start suggestion in one list, with a before/after preview.
        item(key = "cue_suggestions") { CueSuggestionsRow(onOpen = { onNavigate(SettingsCueSuggestions) }) }

        settingsHeader("files") { stringResource(R.string.settings_library_files_header) }
        item(key = "tag_repair") { TagRepairRow(snackbar) }
        // D-121: All files access is how tags are written; its state, a grant button and the diagnostics page.
        item(key = "all_files_access") { FileAccessRow() }
        item(key = "file_access_diag") {
            SettingsRow(
                stringResource(R.string.settings_file_diag_title), icon = Icons.Rounded.BugReport,
                subtitle = stringResource(R.string.settings_file_diag_sub), chevron = true,
                onClick = { onNavigate(SettingsFileAccess) },
            )
        }
        // Recently deleted: songs deleted from Folders wait here for 30 days (restore or delete for good).
        item(key = "trash") {
            SettingsRow(
                stringResource(R.string.fileops_trash_title), icon = Icons.Rounded.RestoreFromTrash,
                subtitle = stringResource(R.string.fileops_trash_subtitle), chevron = true,
                onClick = { onNavigate(SettingsTrash) },
            )
        }

        settingsHeader("sheets") { stringResource(R.string.settings_library_sheets_header) }
        // CUE sheets: only a folder picked with the folder picker (SAF) can be read; off by default.
        item(key = "cue_scan") {
            SwitchRow(
                title = stringResource(R.string.settings_library_cue_scan),
                checked = settings.cueScan,
                onCheckedChange = { v ->
                    scope.launch {
                        settingsRepository.setCueScan(v)
                        if (v) runSync()
                    }
                },
                icon = Icons.Rounded.Album,
                subtitle = stringResource(
                    if (settings.scanFolderUri == null) R.string.settings_library_cue_scan_needs_folder else R.string.settings_library_cue_scan_sub,
                ),
            )
        }
        item(key = "cue_single_file") {
            SwitchRow(
                title = stringResource(R.string.settings_library_cue_single_file),
                checked = settings.cueSingleFile,
                onCheckedChange = { v -> scope.launch { settingsRepository.setCueSingleFile(v) } },
                icon = Icons.Rounded.Album,
                subtitle = stringResource(R.string.settings_library_cue_single_file_sub),
                enabled = settings.cueScan,
            )
        }
        item(key = "m3u_relative") {
            SwitchRow(
                title = stringResource(R.string.settings_library_m3u_relative),
                checked = settings.m3uRelativePaths,
                onCheckedChange = { v -> scope.launch { settingsRepository.setM3uRelativePaths(v) } },
                icon = Icons.Rounded.FileDownload,
                subtitle = stringResource(R.string.settings_library_m3u_relative_sub),
            )
        }
    }
}

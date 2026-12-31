package de.yurtemre.sonora.ui.screens.settings.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.permissions.FolderPicker
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.platform.TreeUriPaths
import de.yurtemre.sonora.shared.queue.isEmpty
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.SyncOutcome
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.components.DialogAction
import de.yurtemre.sonora.ui.components.SonoraDialog
import de.yurtemre.sonora.ui.screens.settings.ChipsRow
import de.yurtemre.sonora.ui.screens.settings.LibrarySyncCard
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.playback.secondsLabel
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Library: the music folder and its sync (SET-01), what stays out of the library, and CUE and playlist files. */
@Composable
fun SettingsLibraryRoute(onBack: () -> Unit) {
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
    // A setting changed during a sync needs another one after it, so each is asked for; only the last one tells.
    var asked by remember { mutableIntStateOf(0) }
    val syncing = repoSyncing || asked > 0

    fun runSync() {
        asked++
        scope.launch {
            val outcome = libraryRepository.sync()
            if (--asked > 0) return@launch
            val msg = when (outcome) {
                is SyncOutcome.Success -> {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    contextRes.getQuantityString(
                        R.plurals.settings_library_sync_done, outcome.songCount, outcome.songCount,
                        (outcome.durationMs / 100) / 10.0,
                    )
                }
                SyncOutcome.FolderMissing -> contextRes.getString(R.string.settings_library_sync_folder_missing)
                SyncOutcome.NoAccess -> contextRes.getString(R.string.settings_library_sync_no_access)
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
        settingsGroup("exclusions", { stringResource(R.string.settings_library_exclusions_header) }) {
            settings.excludedFolders.sorted().forEach { path ->
                row("excluded_$path") {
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
            }
            row("exclude_add") {
                SettingsRow(
                    stringResource(R.string.settings_library_exclude_folder), icon = Icons.Rounded.CreateNewFolder,
                    subtitle = stringResource(R.string.settings_library_exclude_folder_sub),
                    onClick = { excludeLauncher.launch(null) },
                )
            }
            row("min_length") {
                ChipsRow(
                    title = stringResource(R.string.settings_library_min_length),
                    options = AppSettings.MIN_TRACK_LENGTH_OPTIONS,
                    selected = settings.minTrackLengthSeconds,
                    label = { secondsLabel(it) },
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
            row("nomedia") {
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
            row("hidden_songs") {
                val hiddenPaths by settingsRepository.hiddenSongPaths.collectAsStateWithLifecycle(emptySet())
                var showHidden by remember { mutableStateOf(false) }
                SettingsRow(
                    title = stringResource(R.string.settings_hidden_songs_title),
                    subtitle = if (hiddenPaths.isEmpty()) stringResource(R.string.settings_hidden_songs_none)
                    else pluralStringResource(R.plurals.settings_hidden_songs_count, hiddenPaths.size, hiddenPaths.size),
                    icon = Icons.Rounded.MusicOff,
                    enabled = hiddenPaths.isNotEmpty(),
                    onClick = { showHidden = true },
                )
                if (showHidden && hiddenPaths.isNotEmpty()) {
                    HiddenSongsDialog(
                        paths = hiddenPaths,
                        onUnhide = { scope.launch { settingsRepository.unhideSong(it) } },
                        onUnhideAll = {
                            showHidden = false
                            scope.launch { settingsRepository.unhideAllSongs() }
                        },
                        onDismiss = { showHidden = false },
                    )
                }
            }
        }
        settingsGroup("sheets", { stringResource(R.string.settings_library_sheets_header) }) {
            // CUE sheets: only a folder picked with the folder picker (SAF) can be read; off by default.
            row("cue_scan") {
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
            row("cue_single_file") {
                SwitchRow(
                    title = stringResource(R.string.settings_library_cue_single_file),
                    checked = settings.cueSingleFile,
                    onCheckedChange = { v -> scope.launch { settingsRepository.setCueSingleFile(v) } },
                    icon = Icons.Rounded.AudioFile,
                    subtitle = stringResource(R.string.settings_library_cue_single_file_sub),
                    enabled = settings.cueScan,
                )
            }
            row("m3u_relative") {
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
}

@Composable
private fun HiddenSongsDialog(paths: Set<String>, onUnhide: (String) -> Unit, onUnhideAll: () -> Unit, onDismiss: () -> Unit) {
    SonoraDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_hidden_songs_title)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(paths.sorted(), key = { it }) { path ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            path.substringAfterLast('/'),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { onUnhide(path) }) { Text(stringResource(R.string.settings_hidden_songs_unhide)) }
                    }
                }
            }
        },
        confirm = DialogAction(stringResource(R.string.settings_hidden_songs_unhide_all), onClick = onUnhideAll),
        dismiss = DialogAction(stringResource(R.string.settings_hidden_songs_close), onClick = onDismiss),
    )
}

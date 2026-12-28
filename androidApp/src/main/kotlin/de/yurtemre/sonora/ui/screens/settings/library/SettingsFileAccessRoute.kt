package de.yurtemre.sonora.ui.screens.settings.library

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.permissions.FolderPicker
import de.yurtemre.sonora.permissions.StorageAccess
import de.yurtemre.sonora.permissions.TagAccessDialogs
import de.yurtemre.sonora.permissions.rememberTagAccessFixer
import de.yurtemre.sonora.platform.FileAccessDiagnostics
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.fileops.AccessChannel
import de.yurtemre.sonora.shared.fileops.AccessDecision
import de.yurtemre.sonora.shared.fileops.AccessGrant
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.queue.isEmpty
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import de.yurtemre.sonora.ui.screens.settings.settingsHeader
import de.yurtemre.sonora.ui.sheets.tagProblemMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

private const val MAX_SEARCH_RESULTS = 20

/**
 * Settings › Cleanup and files › File access diagnostics (D-121): the system's grants, each storage volume and picked folder with
 * read/write, and for one song (the current one or picked by search) its read and write route, every probe with its
 * exception and errno, and the detected format. Nothing is written. "Copy report" puts it all on the clipboard.
 */
@Composable
fun SettingsFileAccessRoute(onBack: () -> Unit) {
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val library: LibraryRepository = koinInject()
    val playback: PlaybackConnection = koinInject()
    val songs by library.allSongs.collectAsStateWithLifecycle(emptyList())
    val player by playback.player.collectAsStateWithLifecycle()

    var refresh by remember { mutableIntStateOf(0) }
    var system by remember { mutableStateOf(FileAccessDiagnostics.system(context)) }
    var volumes by remember { mutableStateOf<List<FileAccessDiagnostics.Volume>>(emptyList()) }
    var trees by remember { mutableStateOf<List<FileAccessDiagnostics.Tree>>(emptyList()) }
    var picked by remember { mutableStateOf<Song?>(null) }
    var check by remember { mutableStateOf<FileAccessDiagnostics.SongCheck?>(null) }
    var query by remember { mutableStateOf("") }

    val fixer = rememberTagAccessFixer(onChanged = { refresh++ })
    TagAccessDialogs(fixer)
    val upgrade = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) FolderPicker.persistWritable(context, uri)
        refresh++
    }
    // Coming back from the system settings page re-reads everything.
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }

    LaunchedEffect(refresh, picked) {
        system = FileAccessDiagnostics.system(context)
        volumes = withContext(Dispatchers.IO) { FileAccessDiagnostics.volumes(context) }
        trees = withContext(Dispatchers.IO) { FileAccessDiagnostics.trees(context) }
        check = picked?.let { FileAccessDiagnostics.check(context, it) }
    }

    val yes = stringResource(R.string.diag_granted)
    val no = stringResource(R.string.diag_not_granted)
    val ok = stringResource(R.string.diag_ok)
    val failed = stringResource(R.string.diag_failed)
    fun granted(b: Boolean) = if (b) yes else no
    fun okFailed(b: Boolean) = if (b) ok else failed

    SettingsScaffold(stringResource(R.string.settings_file_diag_title), onBack, snackbar = snackbar) {
        item(key = "intro") { SettingsNote(stringResource(R.string.diag_intro)) }
        settingsGroup("system_group", { stringResource(R.string.diag_system) }) {
            row("system") {
                Column(Modifier.padding(vertical = 12.dp)) {
                    SettingsNote(stringResource(R.string.diag_api, system.sdk))
                    if (system.sdk >= 30) {
                        SettingsNote(stringResource(R.string.diag_all_files, granted(system.allFiles)))
                    } else {
                        SettingsNote(stringResource(R.string.diag_legacy_write, granted(system.legacyWrite)))
                        if (system.sdk == 29) SettingsNote(stringResource(R.string.diag_legacy_storage, granted(system.legacyStorage)))
                    }
                    SettingsNote(stringResource(R.string.diag_audio, granted(system.audioRead)))
                    if (!fixer.fileAccessGranted) {
                        TextButton(onClick = { fixer.requestFileAccess() }, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text(stringResource(if (Build.VERSION.SDK_INT >= 30) R.string.file_access_allow_all else R.string.album_lookup_folder_allow))
                        }
                    }
                }
            }
        }
        settingsGroup("volumes", { stringResource(R.string.diag_volumes) }) {
            volumes.forEach { v ->
                row("v_" + v.path) {
                    SettingsRow(
                        v.label, icon = Icons.Rounded.SdStorage,
                        subtitle = stringResource(R.string.diag_volume_line, v.label, v.path, okFailed(v.read), okFailed(v.write)),
                    )
                }
            }
        }
        settingsGroup("trees", { stringResource(R.string.diag_trees) }) {
            if (trees.isEmpty()) row("no_trees") { SettingsRow(stringResource(R.string.diag_no_trees)) }
            trees.forEach { t ->
                row("t_" + t.uri) {
                    SettingsRow(
                        t.path ?: t.uri, icon = Icons.Rounded.FolderOpen,
                        subtitle = stringResource(R.string.diag_tree_line, t.path ?: t.uri, okFailed(t.read), okFailed(t.write)),
                    )
                    if (!t.write) {
                        TextButton(onClick = { runCatching { upgrade.launch(Uri.parse(t.uri)) } }, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text(stringResource(R.string.diag_upgrade))
                        }
                    }
                }
            }
        }
        settingsHeader("song") { stringResource(R.string.diag_song) }
        item(key = "song_pick") {
            val current = player.currentSong
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picked = current; query = "" }, enabled = current != null, modifier = Modifier.testTag("diag_current_song")) {
                    Text(stringResource(R.string.diag_song_current))
                }
                if (picked != null) TextButton(onClick = { refresh++ }) { Text(stringResource(R.string.diag_retest)) }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.diag_song_search)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("diag_song_search"),
            )
        }
        val q = query.trim()
        if (q.length >= 2) {
            val hits = songs.asSequence().filter {
                it.title.contains(q, ignoreCase = true) || it.artist.contains(q, ignoreCase = true) || it.filePath.contains(q, ignoreCase = true)
            }.take(MAX_SEARCH_RESULTS).toList()
            items(hits, key = { "s_" + it.id }) { s ->
                SettingsRow(s.title, icon = Icons.Rounded.MusicNote, subtitle = s.filePath, onClick = { picked = s; query = "" })
            }
        }
        item(key = "song_result") {
            val c = check
            if (c == null) {
                SettingsNote(stringResource(R.string.diag_song_none))
            } else {
                Text(c.song.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                SettingsNote(stringResource(R.string.diag_path, c.path))
                SettingsNote(stringResource(R.string.diag_format, c.format?.label ?: stringResource(R.string.diag_format_unknown)))
                SettingsNote(stringResource(R.string.diag_read_route, decisionText(c.read)))
                SettingsNote(stringResource(R.string.diag_write_route, decisionText(c.write)))
                Text(stringResource(R.string.diag_probes), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                c.probes.forEach { (name, p) -> SettingsNote(FileAccessDiagnostics.probeLine(name, p)) }
            }
        }
        item(key = "copy") {
            Button(
                onClick = {
                    val text = FileAccessDiagnostics.report(system, volumes, trees, check)
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SonoraKMP", text)) // l10n-ignore
                    scope.launch { snackbar.showSnackbar(res.getString(R.string.diag_copied)) }
                },
                modifier = Modifier.padding(16.dp).testTag("diag_copy"),
            ) { Text(stringResource(R.string.diag_copy)) }
        }
    }
}

@Composable
private fun channelText(c: AccessChannel): String = stringResource(
    when (c) {
        AccessChannel.DirectFile -> R.string.diag_channel_file
        AccessChannel.SafTree -> R.string.diag_channel_tree
        AccessChannel.MediaStore -> R.string.diag_channel_media
    },
)

@Composable
private fun grantText(g: AccessGrant): String = stringResource(
    when (g) {
        AccessGrant.AllFiles -> R.string.diag_grant_all_files
        AccessGrant.RestartToApply -> R.string.diag_grant_restart
        AccessGrant.LegacyWrite -> R.string.diag_grant_legacy
        AccessGrant.SafTree -> R.string.diag_grant_tree
        AccessGrant.MediaStoreWrite -> R.string.diag_grant_media
    },
)

@Composable
private fun decisionText(d: AccessDecision): String = when (d) {
    is AccessDecision.Ready -> channelText(d.channel)
    is AccessDecision.NeedsGrant ->
        if (d.fallback == AccessChannel.MediaStore) stringResource(R.string.diag_needs_fallback, grantText(d.grant))
        else stringResource(R.string.diag_needs, grantText(d.grant))
    is AccessDecision.Blocked -> stringResource(R.string.diag_blocked, tagProblemMessage(d.problem))
}

/** Settings › Cleanup and files row: All files access granted, or a tap to grant it (the legacy write permission below API 30). */
@Composable
fun FileAccessRow() {
    val context = LocalContext.current
    val fixer = rememberTagAccessFixer(onChanged = {})
    TagAccessDialogs(fixer)
    val granted = fixer.fileAccessGranted
    SettingsRow(
        title = stringResource(if (Build.VERSION.SDK_INT >= 30) R.string.settings_all_files_title else R.string.settings_file_access_legacy_title),
        icon = Icons.Rounded.FolderOpen,
        subtitle = stringResource(if (granted) R.string.settings_all_files_granted else R.string.settings_all_files_missing),
        onClick = if (granted) {
            // Already granted: the system page still lets the owner turn it off again.
            { if (Build.VERSION.SDK_INT >= 30) StorageAccess.openAllFilesSettings(context) }
        } else {
            { fixer.requestFileAccess() }
        },
        modifier = Modifier.testTag("settings_all_files_access"),
    )
}

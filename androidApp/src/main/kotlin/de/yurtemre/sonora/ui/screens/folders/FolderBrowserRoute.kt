package de.yurtemre.sonora.ui.screens.folders

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.files.FileService
import de.yurtemre.sonora.shared.platform.TreeUriPaths
import de.yurtemre.sonora.ui.components.rememberSelectionState
import de.yurtemre.sonora.permissions.StorageAccessRationale
import de.yurtemre.sonora.permissions.rememberStorageAccess
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.fileops.DeleteResult
import de.yurtemre.sonora.shared.fileops.MoveResult
import de.yurtemre.sonora.shared.fileops.Refusal
import de.yurtemre.sonora.shared.fileops.RenameResult
import de.yurtemre.sonora.shared.fileops.RestoreResult
import de.yurtemre.sonora.shared.fileops.TrashEntry
import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.ui.sheets.SongSheetAction
import de.yurtemre.sonora.shared.library.FolderBrowser
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.components.ScreenExplainer
import de.yurtemre.sonora.ui.components.SongRow
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.navigation.albumKeyOf
import de.yurtemre.sonora.ui.navigation.artistKeyOf
import de.yurtemre.sonora.ui.sheets.SongActionsHost
import de.yurtemre.sonora.ui.sheets.rememberSongActionsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** What one screen of the browser shows; computed off the main thread from the full library (UI-39). */
private data class FolderView(
    val root: String,
    val current: String,
    val listing: FolderBrowser.Listing,
    val crumbs: List<FolderBrowser.Crumb>,
    val allUnder: List<Song>,
)

/**
 * Library > Folders (UI-39): the folder tree derived from the song paths, so it needs no storage permission. Folders
 * open in place (system back goes up one level); play, shuffle and queue work on a folder with everything below it.
 * Long-press selects songs (multi-select bar: Rename for one, Move, Delete); a song's sheet also offers Rename, Move and Delete (files only): they need file access (asked with an
 * in-app rationale), refuse the playing song, and Delete moves the file to Recently deleted with an Undo snackbar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderBrowserRoute(startPath: String, onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val playback: PlaybackConnection = koinInject()
    val library: LibraryRepository = koinInject()
    val songs by library.songs.collectAsStateWithLifecycle(initialValue = null)
    val player by playback.player.collectAsStateWithLifecycle()
    val actions = rememberSongActionsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val files: FileService = koinInject()
    var renameTarget by remember { mutableStateOf<Song?>(null) }
    var deleteTargets by remember { mutableStateOf<List<Song>?>(null) }
    var moveTargets by remember { mutableStateOf<List<Song>?>(null) }
    var moveDest by remember { mutableStateOf<String?>(null) }
    var pendingMove by remember { mutableStateOf<List<Song>?>(null) }
    val selection = rememberSelectionState()
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val picked = uri?.let { TreeUriPaths.treeUriToPath(it) }
        if (picked != null) moveDest = picked
        else if (uri != null) scope.launch { snackbar.showSnackbar(resources.getString(R.string.fileops_move_dest_missing)) }
    }
    val access = rememberStorageAccess(onResult = { granted ->
        if (!granted) scope.launch { snackbar.showSnackbar(resources.getString(R.string.storage_access_denied)) }
    })
    // Empty means "the folder that holds all the music"; resolved once the library has loaded.
    var path by rememberSaveable(startPath) { mutableStateOf(startPath) }

    val view by produceState<FolderView?>(null, songs, path) {
        val all = songs ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val root = FolderBrowser.commonRoot(all)
            val current = path.ifEmpty { root }.let { if (FolderBrowser.isInside(it, root)) FolderBrowser.normalize(it) else root }
            FolderView(
                root = root,
                current = current,
                listing = FolderBrowser.listing(all, current),
                crumbs = FolderBrowser.breadcrumbs(root, current),
                allUnder = FolderBrowser.songsUnder(all, current),
            )
        }
    }
    val v = view
    val atRoot = v == null || v.current == v.root
    BackHandler(enabled = !atRoot && !selection.active) { v?.let { path = FolderBrowser.parentOf(it.current) } }

    // Items older than 30 days leave Recently deleted whenever the browser opens.
    LaunchedEffect(Unit) { files.trashed() }

    fun message(text: String) {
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
                message(resources.getString(if (failed) R.string.fileops_trash_restore_failed else R.string.fileops_trash_restored))
            }
        }
    }

    fun runRename(song: Song, name: String) {
        scope.launch {
            val result = files.rename(song, name)
            if (result is RenameResult.Refused && result.reason == Refusal.NoAccess) {
                access.request()
            } else {
                renameMessage(result, resources)?.let(::message)
            }
        }
    }

    fun runDelete(list: List<Song>) {
        scope.launch {
            val result = files.delete(list)
            val entries = when (result) {
                is DeleteResult.Done -> result.entries
                is DeleteResult.Partial -> result.entries
                is DeleteResult.Refused -> emptyList()
            }
            if (entries.isNotEmpty()) {
                selection.clear()
                undoDelete(entries)
            } else if (result is DeleteResult.Refused && result.reason == Refusal.NoAccess) {
                access.request()
            } else {
                deleteFailureMessage(result, resources)?.let(::message)
            }
        }
    }

    fun runMove(list: List<Song>, dest: String) {
        scope.launch {
            val result = files.move(list, dest)
            if (result is MoveResult.Refused && result.reason == Refusal.NoAccess) {
                access.request()
            } else {
                if (result is MoveResult.Done) selection.clear()
                moveMessage(result, resources, list.size)?.let(::message)
            }
        }
    }

    /** Selected songs of the whole library (a selection can span folders after navigating). */
    fun selectedSongs(): List<Song> = songs.orEmpty().filter { selection.isSelected(it.id) }

    fun queued(list: List<Song>, next: Boolean) {
        if (list.isEmpty()) return
        if (next) playback.playNext(list) else playback.addToQueue(list)
        scope.launch { snackbar.showSnackbar(resources.getString(R.string.batch_added_to_queue, list.size)) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.folders_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.nav_back)) }
                },
                actions = {
                    val all = v?.allUnder.orEmpty()
                    if (all.isNotEmpty()) {
                        IconButton(onClick = { playback.playSong(all.first(), all) }) {
                            Icon(Icons.Rounded.PlayArrow, stringResource(R.string.library_play))
                        }
                        IconButton(onClick = { playback.playShuffled(all) }) {
                            Icon(Icons.Rounded.Shuffle, stringResource(R.string.library_shuffle))
                        }
                        IconButton(onClick = { queued(all, next = false) }) {
                            Icon(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(R.string.library_add_to_queue))
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (selection.active) {
                FileSelectionBar(
                    selection = selection,
                    onSelectAll = { selection.selectAll(v?.listing?.songs.orEmpty().map { it.id }) },
                    onRename = { if (!access.granted) access.request() else selectedSongs().singleOrNull()?.let { renameTarget = it } },
                    onMove = { if (!access.granted) access.request() else moveTargets = selectedSongs() },
                    onDelete = { if (!access.granted) access.request() else deleteTargets = selectedSongs() },
                )
            }
        },
    ) { padding ->
        when {
            v == null -> Box(Modifier.fillMaxSize().padding(padding))
            v.allUnder.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyState(
                    icon = Icons.Rounded.Folder,
                    title = stringResource(R.string.folders_empty_title),
                    subtitle = stringResource(R.string.folders_empty_subtitle),
                )
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                item(key = "explainer") { ScreenExplainer(stringResource(R.string.folders_explainer)) }
                item(key = "crumbs") { Breadcrumbs(v.crumbs) { path = it } }
                items(v.listing.folders, key = { "d:" + it.path }) { folder ->
                    val inside = remember(folder.path, songs) { FolderBrowser.songsUnder(songs.orEmpty(), folder.path) }
                    FolderRow(
                        folder = folder,
                        onOpen = { path = folder.path },
                        onPlay = { inside.firstOrNull()?.let { playback.playSong(it, inside) } },
                        onShuffle = { playback.playShuffled(inside) },
                        onPlayNext = { queued(inside, next = true) },
                        onAddToQueue = { queued(inside, next = false) },
                        modifier = Modifier.animateItem(),
                    )
                }
                items(v.listing.songs, key = { "s:" + it.id }) { song ->
                    SongRow(
                        title = song.displayTitle(),
                        artist = song.artist,
                        durationMs = song.durationMs,
                        artwork = song.artworkPath,
                        showArtwork = true,
                        isPlaying = player.currentSong?.id == song.id,
                        selected = selection.isSelected(song.id),
                        onClick = { if (!selection.onTap(song.id)) playback.playSong(song, v.listing.songs) },
                        onLongClick = { selection.onLongPress(song.id) },
                        onMoreClick = { actions.show(song) },
                        swipeEnabled = !selection.active,
                        swipeActions = de.yurtemre.sonora.ui.components.rememberQueueSwipeActions(song, snackbar),
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
    val renameLabel = stringResource(R.string.fileops_action_rename)
    val deleteLabel = stringResource(R.string.fileops_action_delete)
    val moveLabel = stringResource(R.string.fileops_action_move)
    val needsAccessText = stringResource(R.string.fileops_needs_access)
    val playingText = stringResource(R.string.fileops_playing_now)
    val virtualText = stringResource(R.string.fileops_virtual_track)
    StorageAccessRationale(access)
    renameTarget?.let { song ->
        RenameFileDialog(song, onDismiss = { renameTarget = null }, onConfirm = { name -> renameTarget = null; runRename(song, name) })
    }
    deleteTargets?.let { list ->
        DeleteFilesDialog(list, onDismiss = { deleteTargets = null }, onConfirm = { deleteTargets = null; runDelete(list) })
    }
    moveTargets?.let { list ->
        MoveDestinationDialog(
            songs = songs.orEmpty(),
            root = v?.root ?: "",
            start = v?.current ?: "",
            onChoose = { dest -> moveTargets = null; moveDest = dest; pendingMove = list },
            onOther = { moveTargets = null; pendingMove = list; folderLauncher.launch(null) },
            onDismiss = { moveTargets = null },
        )
    }
    val pending = pendingMove
    moveDest?.let { dest ->
        if (pending != null) {
            ConfirmMoveDialog(
                count = pending.size, dest = dest,
                onDismiss = { moveDest = null; pendingMove = null },
                onConfirm = { moveDest = null; pendingMove = null; runMove(pending, dest) },
            )
        }
    }
    SongActionsHost(
        state = actions,
        snackbarHostState = snackbar,
        extraActions = { song ->
            // Disabled rows say why; tapping one still explains or offers the fix.
            val playing = player.currentSong?.filePath?.let(FolderBrowser::normalize) == FolderBrowser.normalize(song.filePath)
            val renameReason = if (!access.granted) needsAccessText else if (playing) playingText else null
            val deleteReason = renameReason ?: if (CueVirtualSongs.isVirtual(song.id)) virtualText else null
            listOf(
                SongSheetAction(renameLabel, Icons.Rounded.Edit, enabled = renameReason == null, supporting = renameReason) {
                    if (!access.granted) access.request() else if (playing) message(playingText) else renameTarget = song
                },
                SongSheetAction(moveLabel, Icons.Rounded.DriveFileMove, enabled = deleteReason == null, supporting = deleteReason) {
                    if (!access.granted) access.request() else if (deleteReason != null) message(deleteReason) else moveTargets = listOf(song)
                },
                SongSheetAction(deleteLabel, Icons.Rounded.DeleteOutline, destructive = true, enabled = deleteReason == null, supporting = deleteReason) {
                    if (!access.granted) access.request() else if (deleteReason != null) message(deleteReason) else deleteTargets = listOf(song)
                },
            )
        },
        onSelect = { selection.onLongPress(it.id) },
        onGoToAlbum = { onNavigate(albumKeyOf(it)) },
        onGoToArtist = { onNavigate(artistKeyOf(it)) },
    )
}

/** Root-to-here path; every crumb but the last jumps back to that folder. */
@Composable
private fun Breadcrumbs(crumbs: List<FolderBrowser.Crumb>, onOpen: (String) -> Unit) {
    LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(crumbs.size) { i ->
            val crumb = crumbs[i]
            val last = i == crumbs.lastIndex
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    crumb.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (last) FontWeight.Bold else FontWeight.Normal,
                    color = if (last) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.then(if (last) Modifier else Modifier.clickable { onOpen(crumb.path) })
                        .padding(horizontal = 4.dp, vertical = 12.dp),
                )
                if (!last) Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FolderRow(
    folder: FolderBrowser.FolderEntry,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(pluralStringResource(R.plurals.song_count, folder.songCount, folder.songCount)) },
        leadingContent = { Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.cd_more_options)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.library_play)) }, onClick = { menu = false; onPlay() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.library_shuffle)) }, onClick = { menu = false; onShuffle() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.library_play_next)) }, onClick = { menu = false; onPlayNext() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.library_add_to_queue)) }, onClick = { menu = false; onAddToQueue() })
                }
            }
        },
        modifier = modifier.clickable(onClick = onOpen),
    )
}

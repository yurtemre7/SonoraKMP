package de.yurtemre.sonora.ui.screens.folders

import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import de.yurtemre.sonora.playback.api.PlaybackConnection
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
    BackHandler(enabled = !atRoot) { v?.let { path = FolderBrowser.parentOf(it.current) } }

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
                        onClick = { playback.playSong(song, v.listing.songs) },
                        onLongClick = { actions.show(song) },
                        onMoreClick = { actions.show(song) },
                        swipeActions = de.yurtemre.sonora.ui.components.rememberQueueSwipeActions(song, snackbar),
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
    SongActionsHost(
        state = actions,
        snackbarHostState = snackbar,
        onSelect = {},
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

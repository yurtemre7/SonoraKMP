package de.yurtemre.sonora.ui.screens.nowplaying

import androidx.compose.foundation.background
import de.yurtemre.sonora.ui.components.displayTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.RecordModeController
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.QueueItemUi
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.ui.components.SongRow
import de.yurtemre.sonora.ui.components.SongRowAction
import de.yurtemre.sonora.ui.sheets.SaveQueueAsPlaylistDialog
import de.yurtemre.sonora.ui.sheets.SongActionsHost
import de.yurtemre.sonora.ui.sheets.SongSheetAction
import de.yurtemre.sonora.ui.sheets.rememberSongActionsState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * The move (from, to) that brings [moved] in [queue] to where a drag left it in [shown]: behind the entry above it there.
 * The queue may have changed since the drag began, so entries that are gone are passed over. Null when there is nothing
 * to move.
 */
internal fun queueMove(queue: List<Long>, shown: List<Long>, moved: Long): Pair<Int, Int>? {
    val places = HashMap<Long, Int>(queue.size * 2)
    queue.forEachIndexed { i, uid -> places[uid] = i }
    val from = places[moved] ?: return null
    val row = shown.indexOf(moved)
    if (row < 0) return null // swiped away during the drag
    val above = (row - 1 downTo 0).firstNotNullOfOrNull { places[shown[it]] } ?: -1
    val to = if (above < from) above + 1 else above
    return if (to == from) null else from to to
}

/**
 * Up Next queue (UI-18, PLAY-06): current item highlighted, drag handle to reorder, swipe to remove
 * (by entry uid, with undo snackbar that re-inserts at the old index), tap to skip, long-press for the song menu
 * (with "Remove from queue" for that very entry), scroll-to-current,
 * and a button that saves the whole queue as a new playlist (LIB-16).
 */
@Composable
fun UpNextView(
    snackbarHostState: SnackbarHostState,
    onOpenAlbum: (Song) -> Unit,
    onOpenArtist: (Song) -> Unit,
    modifier: Modifier = Modifier,
    connection: PlaybackConnection = koinInject(),
    playlists: PlaylistRepository = koinInject(),
    recordMode: RecordModeController = koinInject(),
) {
    val queue by connection.queue.collectAsStateWithLifecycle()
    val player by connection.player.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    // Local copy so drag feedback is immediate; resynced on every upstream change, after a drag when there is one.
    var items by remember { mutableStateOf(queue.items) }
    /** The entry that has been dragged past others and not been let go yet. */
    var draggedUid by remember { mutableStateOf<Long?>(null) }
    /** The queue [items] was last taken from. While it is still the newest, [items] is ahead of it by edits on their way. */
    var synced by remember { mutableStateOf(queue.items) }
    var beforeDrag by remember { mutableStateOf(queue.items) }
    LaunchedEffect(queue.items) { if (draggedUid == null) { items = queue.items; synced = queue.items } }
    val currentUid = queue.items.getOrNull(queue.currentIndex)?.entryUid ?: player.currentEntryUid
    // "Play as record": rows carry their side while the queue is that album (RecordModeController tells which).
    val record by recordMode.view.collectAsStateWithLifecycle()
    val sideA = stringResource(R.string.record_side_a)
    val sideB = stringResource(R.string.record_side_b)

    // Only one played song is shown above the current one, so the current song sits second and is in view
    // without scrolling. The full history stays in the queue; [offset] maps list rows to queue positions.
    // It is held still during a drag so rows don't shift under the finger.
    var offset by remember { mutableIntStateOf(0) }
    // Entry the user tapped: once it is current, the list returns to the top so it shows as the 2nd row.
    var scrollToTappedUid by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(items, currentUid, draggedUid) {
        if (draggedUid != null) return@LaunchedEffect
        offset = (items.indexOfFirst { it.entryUid == currentUid } - 1).coerceAtLeast(0)
        if (scrollToTappedUid != null && scrollToTappedUid == currentUid) {
            scrollToTappedUid = null
            // Rows keep their scroll anchor by key, so dropping the played rows alone leaves the list where it was.
            withFrameNanos { } // let the new offset lay out first
            listState.animateScrollToItem(0)
        }
    }
    val shown = remember(items, offset) { items.drop(offset) }

    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        if (draggedUid == null) beforeDrag = items
        draggedUid = from.key as Long
        items = items.toMutableList().apply { add(to.index + offset, removeAt(from.index + offset)) }
    }
    /** The end of a drag, however it came: one queue edit for the whole way, in terms of the queue as it is now. */
    fun drop() {
        val uid = draggedUid ?: return
        draggedUid = null
        val now = connection.queue.value.items
        val changed = now != synced
        val base = if (changed) now else beforeDrag // an earlier edit may still be on its way: the queue does not show it yet
        val move = queueMove(base.map { it.entryUid }, items.map { it.entryUid }, uid)
        val moved = if (move == null) base else base.toMutableList().apply { add(move.second, removeAt(move.first)) }
        if (changed) { items = moved; synced = now }
        if (move != null) connection.moveQueueItem(uid, moved.getOrNull(move.second - 1)?.entryUid)
    }
    LaunchedEffect(reorderState.isAnyItemDragging, draggedUid) { if (!reorderState.isAnyItemDragging) drop() }
    DisposableEffect(connection) { onDispose { drop() } }

    var showSaveDialog by remember { mutableStateOf(false) }
    val savedText = stringResource(R.string.sheets_dialog_saved_queue, "%s")
    val saveFailedText = stringResource(R.string.sheets_dialog_save_queue_failed)
    val removedText = stringResource(R.string.up_next_removed, "%s")
    val undoLabel = stringResource(R.string.up_next_undo)
    /** [index] is the queue position (not the list row). */
    fun remove(item: QueueItemUi, index: Int) {
        items = items.filterNot { it.entryUid == item.entryUid }
        connection.removeFromQueue(item.entryUid)
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = removedText.replace("%s", item.song.title),
                actionLabel = undoLabel,
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                connection.insertQueueItem(item.song.id, index)
            }
        }
    }

    val removeLabel = stringResource(R.string.up_next_remove)
    // The menu is about a song, "Remove from queue" about this entry of it (a song can be queued twice).
    val actions = rememberSongActionsState()
    var menuUid by remember { mutableStateOf<Long?>(null) }
    AppThemedPopup {
        SongActionsHost(
            state = actions,
            snackbarHostState = snackbarHostState,
            onGoToAlbum = onOpenAlbum,
            onGoToArtist = onOpenArtist,
            extraActions = {
                listOf(
                    SongSheetAction(removeLabel, Icons.Rounded.PlaylistRemove, destructive = true) {
                        val index = items.indexOfFirst { it.entryUid == menuUid }
                        if (index >= 0) remove(items[index], index)
                    },
                )
            },
        )
    }

    if (items.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.AutoMirrored.Filled.QueueMusic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.up_next_empty),
                    modifier = Modifier.padding(start = 12.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    val upLabel = stringResource(R.string.up_next_move_up)
    val downLabel = stringResource(R.string.up_next_move_down)
    val handleLabel = stringResource(R.string.up_next_drag_handle)

    // The list ends above the floating buttons, so the last rows can be scrolled clear of them.
    var buttonsHeight by remember { mutableIntStateOf(0) }
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = with(LocalDensity.current) { buttonsHeight.toDp() }),
        ) {
            itemsIndexed(shown, key = { _, it -> it.entryUid }) { row, item ->
                val index = row + offset
                ReorderableItem(reorderState, key = item.entryUid) { dragging ->
                    val dismissState = rememberSwipeToDismissBoxState()
                    SwipeToDismissBox(
                        state = dismissState,
                        onDismiss = { remove(item, index) },
                        backgroundContent = {
                            // Only while swiping: the background must not show through a see-through row over a cover.
                            if (dismissState.dismissDirection != SwipeToDismissBoxValue.Settled) Box(
                                Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.errorContainer)
                                    .padding(horizontal = 24.dp),
                                contentAlignment = Alignment.CenterEnd,
                            ) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        },
                    ) {
                        val isCurrent = item.entryUid == currentUid
                        // Current song: a quiet full-width tint (row and drag handle) plus the playing bars and
                        // accent title from SongRow; readable in light, dark and every dynamic scheme.
                        Row(
                            Modifier.fillMaxWidth().background(
                                when {
                                    // Lifted by a drag: opaque, so it does not show the rows it passes over.
                                    dragging -> baseColorScheme().surfaceContainerHighest
                                    isCurrent -> MaterialTheme.colorScheme.surfaceContainerHighest
                                    // Over a cover (a cover-led style) the rows are see-through: the solved scrim already guarantees the text.
                                    LocalCoverScrims.current != null -> Color.Transparent
                                    else -> MaterialTheme.colorScheme.surface
                                },
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SongRow(
                                title = item.song.displayTitle(),
                                artist = item.song.artist,
                                durationMs = item.song.durationMs,
                                onClick = {
                                    // Already current: nothing changes upstream, so scroll right away.
                                    if (isCurrent) scope.launch { listState.animateScrollToItem((row - 1).coerceAtLeast(0)) }
                                    else scrollToTappedUid = item.entryUid
                                    connection.skipToQueueItem(item.entryUid)
                                },
                                onMoreClick = { menuUid = item.entryUid; actions.show(item.song) },
                                modifier = Modifier.weight(1f),
                                artwork = item.song.artworkPath,
                                showArtwork = true,
                                isPlaying = isCurrent,
                                supportingText = record?.let { if (index < it.sideACount) sideA else sideB },
                                accessibilityActions = buildList {
                                    add(SongRowAction(removeLabel) { remove(item, index) })
                                    if (index > 0) add(SongRowAction(upLabel) {
                                        connection.moveQueueItem(item.entryUid, items.getOrNull(index - 2)?.entryUid)
                                    })
                                    if (index < items.lastIndex) add(SongRowAction(downLabel) {
                                        connection.moveQueueItem(item.entryUid, items[index + 1].entryUid)
                                    })
                                },
                            )
                            IconButton(
                                onClick = {},
                                modifier = Modifier.draggableHandle().size(48.dp),
                            ) {
                                Icon(Icons.Filled.DragHandle, contentDescription = handleLabel)
                            }
                        }
                    }
                }
            }
        }
        val currentRow = shown.indexOfFirst { it.entryUid == currentUid }
        val hasUpcoming = queue.currentIndex in 0 until items.lastIndex
        val clearedText = stringResource(R.string.up_next_cleared_upcoming)
        val restoredText = stringResource(R.string.up_next_restored_previous)
        Column(
            modifier = Modifier.align(Alignment.BottomEnd).onSizeChanged { buttonsHeight = it.height }.padding(16.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (queue.canUndoQueueChange) {
                SmallFloatingActionButton(onClick = {
                    connection.restorePreviousQueue()
                    scope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(message = restoredText, duration = SnackbarDuration.Short)
                    }
                }) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Undo,
                        contentDescription = stringResource(R.string.up_next_restore_previous),
                    )
                }
            }
            if (hasUpcoming) {
                SmallFloatingActionButton(onClick = {
                    connection.clearUpcomingQueue()
                    scope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        val result = snackbarHostState.showSnackbar(
                            message = clearedText,
                            actionLabel = undoLabel,
                            duration = SnackbarDuration.Short,
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            connection.restorePreviousQueue()
                        }
                    }
                }) {
                    Icon(
                        Icons.Rounded.ClearAll,
                        contentDescription = stringResource(R.string.up_next_clear_upcoming),
                    )
                }
            }
            SmallFloatingActionButton(onClick = { showSaveDialog = true }) {
                Icon(
                    Icons.AutoMirrored.Filled.PlaylistAdd,
                    contentDescription = stringResource(R.string.save_queue_as_playlist),
                )
            }
            if (currentRow >= 0) {
                SmallFloatingActionButton(
                    onClick = { scope.launch { listState.animateScrollToItem((currentRow - 1).coerceAtLeast(0)) } },
                ) {
                    Icon(
                        Icons.Filled.MyLocation,
                        contentDescription = stringResource(R.string.up_next_scroll_to_current),
                    )
                }
            }
        }
    }

    if (showSaveDialog) AppThemedPopup {
        SaveQueueAsPlaylistDialog(
            onSave = { name ->
                val ids = items.map { it.song.id }
                scope.launch {
                    val message = try {
                        playlists.createFromQueue(name, ids)
                        savedText.replace("%s", name)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        saveFailedText
                    }
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Short)
                }
            },
            onDismiss = { showSaveDialog = false },
        )
    }
}

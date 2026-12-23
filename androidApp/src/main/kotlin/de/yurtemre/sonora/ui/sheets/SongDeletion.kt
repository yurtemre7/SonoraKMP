package de.yurtemre.sonora.ui.sheets

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.files.FileService
import de.yurtemre.sonora.jam.JamGuardedPlayback
import de.yurtemre.sonora.permissions.StorageAccessRationale
import de.yurtemre.sonora.permissions.StorageAccessState
import de.yurtemre.sonora.permissions.rememberStorageAccess
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.QueueItemUi
import de.yurtemre.sonora.shared.fileops.DeleteResult
import de.yurtemre.sonora.shared.fileops.Refusal
import de.yurtemre.sonora.shared.fileops.RestoreResult
import de.yurtemre.sonora.shared.fileops.TrashEntry
import de.yurtemre.sonora.shared.library.FolderBrowser
import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.ui.screens.folders.DeleteFilesDialog
import de.yurtemre.sonora.ui.screens.folders.deleteFailureMessage
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.currentKoinScope
import org.koin.compose.koinInject

/** Entry point of [rememberSongDeletion]: [request] asks before anything is deleted, [action] is the menu row. */
class SongDeletion internal constructor(
    private val access: StorageAccessState,
    private val ask: (List<Song>) -> Unit,
    private val row: (Song) -> SongSheetAction,
) {
    /** Shows the confirmation for [songs], or the file access rationale first when access is missing. */
    fun request(songs: List<Song>) {
        if (!access.granted) access.request() else if (songs.isNotEmpty()) ask(songs)
    }

    /** The "Delete" row for [song]; dimmed with the reason when it cannot be deleted right now. */
    fun action(song: Song): SongSheetAction = row(song)
}

/**
 * Deleting songs from any screen (UI-43): the confirmation, the file access rationale, `FileService.delete` (30 days in
 * Recently deleted) and an Undo snackbar on [snackbar]. Entries of a deleted song leave the queue with it, and Undo puts
 * them back while the queue is otherwise unchanged. [onDeleted] runs once something was deleted.
 */
@Composable
fun rememberSongDeletion(snackbar: SnackbarHostState, onDeleted: () -> Unit = {}): SongDeletion {
    val koin = currentKoinScope()
    val playback: PlaybackConnection = koinInject()
    val library: LibraryRepository = koinInject()
    val player by playback.player.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val latestOnDeleted by rememberUpdatedState(onDeleted)
    var targets by remember { mutableStateOf<List<Song>?>(null) }

    fun message(text: String) = scope.launch {
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(text)
    }

    val access = rememberStorageAccess(onResult = { granted ->
        if (!granted) message(resources.getString(R.string.storage_access_denied))
    })

    suspend fun undo(files: FileService, entries: List<TrashEntry>, queueBefore: List<QueueItemUi>, removed: Set<Long>) {
        // Leaving the screen must not stop halfway: a restored file still needs its library sync.
        val failed = withContext(NonCancellable) {
            val restored = mutableMapOf<String, String>()
            val results = entries.map { files.restore(it) }
            results.filterIsInstance<RestoreResult.Done>().forEach { restored += it.oldToNew }
            val rest = queueBefore.map { it.entryUid }.filterNot { it in removed }
            if (removed.isNotEmpty() && playback.queue.value.items.map { it.entryUid } == rest) {
                queueBefore.forEachIndexed { index, item ->
                    if (item.entryUid !in removed) return@forEachIndexed
                    val song = restored[item.song.filePath]?.let { library.getSongByPath(it) } ?: return@forEachIndexed
                    playback.insertQueueItem(song.id, index)
                }
            }
            results.any { it !is RestoreResult.Done }
        }
        message(resources.getString(if (failed) R.string.fileops_trash_restore_failed else R.string.fileops_trash_restored))
    }

    fun run(songs: List<Song>) {
        scope.launch {
            // Created on first use: most screens with a song menu never delete anything.
            val files = koin.get<FileService>()
            // A Jam guest's queue mirrors the host's, so it is left alone.
            val ownQueue = (playback as? JamGuardedPlayback)?.holdsOwnPlayback != true
            val queueBefore = if (ownQueue) playback.queue.value.items else emptyList()
            val removed = mutableSetOf<Long>()
            val result = withContext(NonCancellable) {
                files.delete(songs).also { result ->
                    val gone = result.entries().flatMapTo(HashSet()) { e -> e.files.map { it.originalPath } }
                    queueBefore.filter { it.song.filePath in gone }.forEach { removed += it.entryUid; playback.removeFromQueue(it.entryUid) }
                }
            }
            val entries = result.entries()
            when {
                entries.isNotEmpty() -> {
                    latestOnDeleted()
                    snackbar.currentSnackbarData?.dismiss()
                    val answer = snackbar.showSnackbar(
                        message = resources.getQuantityString(R.plurals.fileops_deleted, entries.size, entries.size),
                        actionLabel = resources.getString(R.string.fileops_undo),
                        duration = SnackbarDuration.Long,
                    )
                    if (answer == SnackbarResult.ActionPerformed) undo(files, entries, queueBefore, removed)
                }
                result is DeleteResult.Refused && result.reason == Refusal.NoAccess -> access.request()
                else -> deleteFailureMessage(result, resources)?.let(::message)
            }
        }
    }

    StorageAccessRationale(access)
    targets?.let { songs ->
        DeleteFilesDialog(songs, onDismiss = { targets = null }, onConfirm = { targets = null; run(songs) })
    }

    return SongDeletion(
        access = access,
        ask = { targets = it },
        row = { song ->
            val playing = player.currentSong?.filePath?.let(FolderBrowser::normalize) == FolderBrowser.normalize(song.filePath)
            val blocked = when {
                playing -> resources.getString(R.string.fileops_playing_now)
                CueVirtualSongs.isVirtual(song.id) -> resources.getString(R.string.fileops_virtual_track)
                else -> null
            }
            // A disabled row says why; tapping it still explains or offers the fix.
            val reason = if (access.granted) blocked else resources.getString(R.string.fileops_needs_access)
            SongSheetAction(
                resources.getString(R.string.fileops_action_delete), Icons.Rounded.DeleteOutline,
                destructive = true, enabled = reason == null, supporting = reason,
            ) {
                if (!access.granted) access.request() else if (blocked != null) message(blocked) else targets = listOf(song)
            }
        },
    )
}

private fun DeleteResult.entries(): List<TrashEntry> = when (this) {
    is DeleteResult.Done -> entries
    is DeleteResult.Partial -> entries
    is DeleteResult.Refused -> emptyList()
}

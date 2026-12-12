package de.yurtemre.sonora.files

import android.content.Context
import android.media.MediaScannerConnection
import de.yurtemre.sonora.devicesync.DeviceSyncController
import de.yurtemre.sonora.devicesync.DeviceSyncState
import de.yurtemre.sonora.permissions.StorageAccess
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.fileops.DeleteResult
import de.yurtemre.sonora.shared.fileops.FileActions
import de.yurtemre.sonora.shared.fileops.FileOpContext
import de.yurtemre.sonora.shared.fileops.FolderCover
import de.yurtemre.sonora.shared.fileops.FolderCoverResult
import de.yurtemre.sonora.shared.fileops.MoveResult
import de.yurtemre.sonora.shared.fileops.PathRemapper
import de.yurtemre.sonora.shared.fileops.RenameResult
import de.yurtemre.sonora.shared.fileops.RestoreResult
import de.yurtemre.sonora.shared.fileops.TrashEntry
import de.yurtemre.sonora.shared.fileops.TrashStore
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * The folder file actions on Android: rename, move, delete to the app trash (30 days, `files/trash`), restore. The rules
 * live in commonMain (`FileActions`); this class only supplies the file system, the guard state (access, the playing
 * song, a running Device sync) and the rescan afterwards. Nothing changes a file unless the user asked for it.
 */
class FileService(
    private val context: Context,
    private val library: LibraryRepository,
    private val playback: PlaybackConnection,
    private val deviceSync: DeviceSyncController,
    remapper: PathRemapper,
) {
    private val fs = AndroidFileOps()
    private val trash = TrashStore(File(context.filesDir, "trash").path, fs, System::currentTimeMillis)
    private val actions = FileActions(fs, trash, remapper)
    private val opLock = Mutex()

    /** The guard state right now; read fresh for every action. */
    fun guardState(): FileOpContext = FileOpContext(
        hasAccess = StorageAccess.hasAccess(context),
        currentPath = playback.player.value.currentSong?.filePath,
        transferRunning = deviceSync.state.value !is DeviceSyncState.Idle,
    )

    suspend fun rename(song: Song, newBaseName: String): RenameResult = opLock.withLock {
        val result = withContext(Dispatchers.IO) { actions.rename(song, newBaseName, guardState()) }
        if (result is RenameResult.Done) rescan(result.oldToNew.keys + result.oldToNew.values)
        result
    }

    /** Moves [songs] with their CUE sheets and covers into the existing folder [destDir]. */
    suspend fun move(songs: List<Song>, destDir: String): MoveResult = opLock.withLock {
        val result = withContext(Dispatchers.IO) { actions.move(songs, destDir, guardState()) }
        if (result is MoveResult.Done) rescan(result.oldToNew.keys + result.oldToNew.values)
        result
    }

    suspend fun delete(songs: List<Song>): DeleteResult = opLock.withLock {
        val result = withContext(Dispatchers.IO) {
            trash.purgeExpired()
            actions.delete(songs, guardState())
        }
        val entries = when (result) {
            is DeleteResult.Done -> result.entries
            is DeleteResult.Partial -> result.entries
            is DeleteResult.Refused -> emptyList()
        }
        if (entries.isNotEmpty()) rescan(entries.flatMap { e -> e.files.map { it.originalPath } })
        result
    }

    suspend fun restore(entry: TrashEntry): RestoreResult = opLock.withLock {
        val result = withContext(Dispatchers.IO) { actions.restore(entry, guardState()) }
        if (result is RestoreResult.Done) rescan(result.oldToNew.values)
        result
    }

    /** Path of the `folder.jpg` already in [dir] (any letter case), or null. */
    suspend fun existingFolderCover(dir: String): String? = withContext(Dispatchers.IO) { FolderCover.existing(dir, fs) }

    /**
     * Saves [jpeg] as `folder.jpg` in [dir] (see `FolderCover`): needs write access, never replaces an existing file
     * unless [replaceExisting], writes through a temp file. MediaStore learns about the new file afterwards.
     */
    suspend fun saveFolderCover(dir: String, jpeg: ByteArray, replaceExisting: Boolean): FolderCoverResult {
        val result = withContext(Dispatchers.IO) {
            FolderCover.write(dir, jpeg, replaceExisting, guardState().hasAccess, fs)
        }
        if (result is FolderCoverResult.Saved) rescan(listOf(result.path))
        return result
    }

    /** Items still in the trash, newest first; items older than 30 days are removed first. */
    suspend fun trashed(): List<TrashEntry> = withContext(Dispatchers.IO) {
        trash.purgeExpired()
        trash.list()
    }

    suspend fun deleteForever(entry: TrashEntry): Boolean = opLock.withLock {
        withContext(Dispatchers.IO) { trash.delete(entry.id) }
    }

    suspend fun emptyTrash(): Int = opLock.withLock {
        withContext(Dispatchers.IO) { trash.emptyAll() }
    }

    /** MediaStore learns about the changed paths, then the library syncs (relinking by path, D-49). */
    private suspend fun rescan(paths: Collection<String>) {
        val list = paths.distinct().toTypedArray()
        if (list.isNotEmpty()) {
            withTimeoutOrNull(SCAN_TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    val left = AtomicInteger(list.size)
                    MediaScannerConnection.scanFile(context, list, null) { _, _ ->
                        if (left.decrementAndGet() == 0 && cont.isActive) cont.resume(Unit)
                    }
                }
            }
        }
        library.sync()
    }

    private companion object {
        const val SCAN_TIMEOUT_MS = 5_000L
    }
}

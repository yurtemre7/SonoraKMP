package de.yurtemre.sonora.files

import android.content.Context
import android.media.MediaScannerConnection
import android.util.Log
import de.yurtemre.sonora.devicesync.DeviceSyncController
import de.yurtemre.sonora.devicesync.isWorking
import de.yurtemre.sonora.permissions.StorageAccess
import de.yurtemre.sonora.platform.TagFileAccess
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.fileops.DeleteResult
import de.yurtemre.sonora.shared.fileops.FileActions
import de.yurtemre.sonora.shared.fileops.FileOpContext
import de.yurtemre.sonora.shared.fileops.FolderCover
import de.yurtemre.sonora.shared.fileops.FolderCoverResult
import de.yurtemre.sonora.shared.fileops.MoveJournal
import de.yurtemre.sonora.shared.fileops.MoveResult
import de.yurtemre.sonora.shared.fileops.PathRemapper
import de.yurtemre.sonora.shared.fileops.RenameResult
import de.yurtemre.sonora.shared.fileops.RestoreResult
import de.yurtemre.sonora.shared.fileops.TrashEntry
import de.yurtemre.sonora.shared.fileops.TrashStore
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.impl.KeptCopyData
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** [done] of [total] songs are in the new folder. */
data class MoveProgress(val done: Int, val total: Int)

/** The end of a move of [songs] songs. */
data class MoveReport(val result: MoveResult, val songs: Int)

/** Deleted copies, and what the copies that stay took over from them ([FileService.undoDuplicates]). */
class DeletedDuplicates internal constructor(val result: DeleteResult, internal val moved: KeptCopyData.Moved?) {
    /** What is in Recently deleted now. */
    val entries: List<TrashEntry> = when (result) {
        is DeleteResult.Done -> result.entries
        is DeleteResult.Partial -> result.entries
        is DeleteResult.Refused -> emptyList()
    }
}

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
    private val trash: TrashStore,
    moveJournal: MoveJournal,
    private val keptCopyData: KeptCopyData,
    private val scope: CoroutineScope,
) {
    private val fs = AndroidFileOps()
    private val actions = FileActions(fs, trash, remapper, moveJournal)
    private val opLock = Mutex()

    private val _moving = MutableStateFlow<MoveProgress?>(null)

    /** The move that is running now. It goes on when the screen that started it is gone. */
    val moving: StateFlow<MoveProgress?> = _moving.asStateFlow()

    private val _moveReport = MutableStateFlow<MoveReport?>(null)

    /** How the last move ended, until a screen has shown it ([moveReportShown]). */
    val moveReport: StateFlow<MoveReport?> = _moveReport.asStateFlow()

    /** The guard state right now; read fresh for every action. */
    fun guardState(): FileOpContext = FileOpContext(
        hasAccess = StorageAccess.hasAccess(context),
        currentPath = playback.player.value.currentSong?.filePath,
        transferRunning = deviceSync.state.value.isWorking,
    )

    suspend fun rename(song: Song, newBaseName: String): RenameResult = toTheEnd {
        val result = onFiles({ (it as? RenameResult.Done)?.oldToNew }) { actions.rename(song, newBaseName, guardState()) }
        if (result is RenameResult.Done) rescan(result.oldToNew.keys + result.oldToNew.values)
        result
    }

    /** Changes files off the main thread while no tag write is going on; [movedTo] = old to new paths. */
    private suspend fun <T> onFiles(movedTo: (T) -> Map<String, String>? = { null }, change: suspend () -> T): T =
        withContext(Dispatchers.IO) { TagFileAccess.whileNoWrites(context, { movedTo(it).orEmpty() }, change) }

    /** One file action at a time, and with its rescan: leaving the screen that started it does not cut it off. */
    private suspend fun <T> toTheEnd(action: suspend () -> T): T = withContext(NonCancellable) { opLock.withLock { action() } }

    /**
     * Moves [songs] with their CUE sheets and covers into the existing folder [destDir], in the app's scope: many songs
     * can take minutes. [moving] shows how far it is, [moveReport] how it ended.
     */
    fun startMove(songs: List<Song>, destDir: String): Job = scope.launch {
        toTheEnd {
            val result = try {
                onFiles({ (it as? MoveResult.Done)?.oldToNew ?: (it as? MoveResult.Partial)?.oldToNew }) {
                    actions.move(songs, destDir, guardState()) { done, total -> _moving.value = MoveProgress(done, total) }
                }
            } finally {
                _moving.value = null
            }
            _moveReport.value = MoveReport(result, songs.size)
            when (result) {
                is MoveResult.Done -> rescan(result.oldToNew.keys + result.oldToNew.values)
                is MoveResult.Partial -> rescan(result.oldToNew.keys + result.oldToNew.values)
                // The files are back, but a scan during the move may have seen them at the new place.
                MoveResult.Failed -> library.sync()
                is MoveResult.Problem, is MoveResult.Refused -> Unit
            }
        }
    }

    fun moveReportShown(report: MoveReport) {
        _moveReport.compareAndSet(report, null)
    }

    /**
     * A move that the end of the app cut off: gives the songs that did move their data back (D-136). Waits for a move
     * that is running. Without file access the files can't be looked at, so it stays open until there is.
     */
    suspend fun settleMoves() = toTheEnd {
        if (!StorageAccess.hasAccess(context)) return@toTheEnd
        val settled = withContext(Dispatchers.IO) { actions.settleMoves() }
        if (settled.isEmpty()) return@toTheEnd
        _moveReport.value = MoveReport(settled.last(), settled.last().total)
        index(settled.flatMap { it.oldToNew.keys + it.oldToNew.values })
    }

    suspend fun delete(songs: List<Song>): DeleteResult = deleteDuplicates(songs, emptyMap()).result

    /**
     * Deletes [songs]; those in [keptCopies] are duplicates, and the copy that stays takes over their favorites, playlist
     * places, ratings, notes and plays (D-140).
     */
    suspend fun deleteDuplicates(songs: List<Song>, keptCopies: Map<Song, Song>): DeletedDuplicates = toTheEnd {
        val result = onFiles {
            trash.purgeExpired()
            actions.delete(songs, guardState())
        }
        val gone = DeletedDuplicates(result, null).entries.flatMap { e -> e.files.map { it.originalPath } }
        if (gone.isEmpty()) return@toTheEnd DeletedDuplicates(result, null)
        // Before the scan: it drops the deleted songs, and with them the ids their data is stored under.
        val pairs = keptCopies.entries.associate { (song, kept) -> song.filePath to kept.filePath }.filterKeys { it in gone }
        val moved = if (pairs.isEmpty()) null else try {
            keptCopyData.moveToKept(pairs)
        } catch (e: Exception) {
            Log.w(TAG, "the kept copies did not get the data of the deleted ones", e)
            null
        }
        rescan(gone)
        DeletedDuplicates(result, moved)
    }

    /** Brings [deleted] back with everything the kept copies took over. False when a file could not be restored. */
    suspend fun undoDuplicates(deleted: DeletedDuplicates): Boolean = toTheEnd {
        val results = withContext(Dispatchers.IO) { deleted.entries.map { actions.restore(it, guardState()) } }
        val back = results.filterIsInstance<RestoreResult.Done>().flatMap { it.oldToNew.entries }.associate { it.toPair() }
        if (back.isNotEmpty()) {
            try {
                deleted.moved?.let { keptCopyData.moveBack(it, back) }
            } catch (e: Exception) {
                Log.w(TAG, "the restored copies did not get their data back", e)
            }
            rescan(back.values)
        }
        results.all { it is RestoreResult.Done }
    }

    suspend fun restore(entry: TrashEntry): RestoreResult = restore(listOf(entry)).single()

    /** Brings [entries] back, one result each: one that fails does not stop the others. Scans the library once, at the end. */
    suspend fun restore(entries: List<TrashEntry>): List<RestoreResult> = toTheEnd {
        val indexing = Semaphore(PARALLEL_SCANS)
        val results = coroutineScope {
            entries.map { entry ->
                val result = withContext(Dispatchers.IO) {
                    try {
                        actions.restore(entry, guardState())
                    } catch (e: Exception) {
                        Log.w(TAG, "could not restore ${entry.id}", e)
                        RestoreResult.Failed
                    }
                }
                // At once and not with the last one: if the app ends before the scan, the next quiet scan sees that files came back.
                if (result is RestoreResult.Done) launch {
                    try {
                        indexing.withPermit { index(result.oldToNew.values) }
                    } catch (e: Exception) {
                        Log.w(TAG, "could not index ${entry.id}", e) // must not stop the entries still to come
                    }
                }
                result
            }
        }
        if (results.any { it is RestoreResult.Done }) library.sync()
        results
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
        index(paths)
        library.sync()
    }

    private suspend fun index(paths: Collection<String>) {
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
    }

    private companion object {
        const val TAG = "SonoraFiles"
        const val SCAN_TIMEOUT_MS = 5_000L
        const val PARALLEL_SCANS = 4
    }
}

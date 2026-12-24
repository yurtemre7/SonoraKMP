package de.yurtemre.sonora.shared.fileops

import de.yurtemre.sonora.shared.fileops.MoveRecovery.songTotal
import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.random.Random

/** Re-points everything the app stored for a file path (favorites, playlists, stats, ratings, cues, notes, song row). */
fun interface PathRemapper {
    /** [oldToNew]: old absolute path to new absolute path. One transaction; nothing is lost on a collision. */
    suspend fun remap(oldToNew: Map<String, String>)
}

sealed interface RenameResult {
    /** [oldToNew] lists the audio file and every sidecar that was renamed with it. */
    data class Done(val oldToNew: Map<String, String>) : RenameResult
    data class Refused(val reason: Refusal) : RenameResult
    data class Problem(val problem: RenameProblem) : RenameResult
    data object Failed : RenameResult
}

sealed interface MoveResult {
    /** [oldToNew] lists every file that moved (songs, CUE sheets, covers). */
    data class Done(val oldToNew: Map<String, String>) : MoveResult
    data class Refused(val reason: Refusal) : MoveResult

    /**
     * The move ended early (the app was closed, or files could not go back after an error): [moved] of [total] songs are
     * in the new folder with everything that belongs to them, the others where they were.
     */
    data class Partial(val oldToNew: Map<String, String>, val moved: Int, val total: Int) : MoveResult
    data class Problem(val problem: MoveProblem) : MoveResult
    data object Failed : MoveResult
}

sealed interface DeleteResult {
    data class Done(val entries: List<TrashEntry>) : DeleteResult
    data class Refused(val reason: Refusal) : DeleteResult

    /** [entries] were trashed before one failed; the failed one and the rest stay in place. */
    data class Partial(val entries: List<TrashEntry>, val failed: Int) : DeleteResult
}

sealed interface RestoreResult {
    /** [movedTo] differs from the original path when that was taken meanwhile. */
    data class Done(val oldToNew: Map<String, String>) : RestoreResult
    data object Missing : RestoreResult
    data object Failed : RestoreResult
}

/**
 * The file actions of the folder browser: rename, delete to the app trash, restore. Each checks [FileOpGuard] first,
 * works through [FileOps] only and remaps the stored paths afterwards. The caller triggers the rescan. Once files change,
 * a rename or move can't be cancelled: files and database would no longer agree.
 */
class FileActions(
    private val fs: FileOps,
    private val trash: TrashStore,
    private val remapper: PathRemapper,
    private val journal: MoveJournal = MoveJournal.None,
) {
    suspend fun rename(song: Song, newBaseName: String, context: FileOpContext): RenameResult {
        FileOpGuard.check(listOf(song.filePath), context)?.let { return RenameResult.Refused(it) }
        if (CueVirtualSongs.isVirtual(song.id)) return RenameResult.Refused(Refusal.VirtualTrack)
        val plan = when (val r = RenamePlanner.plan(song.filePath, newBaseName, fs)) {
            is RenamePlanResult.Refused -> return RenameResult.Problem(r.problem)
            is RenamePlanResult.Ready -> r.plan
        }
        return withContext(NonCancellable) {
            val outcome = RenameExecutor.runWithRollback(plan, fs) ?: return@withContext RenameResult.Failed
            try {
                remapper.remap(outcome.oldToNew)
                RenameResult.Done(outcome.oldToNew)
            } catch (_: Exception) {
                // The database could not follow: put the CUE texts and files back so path and file agree again.
                RenameExecutor.undo(outcome, fs)
                RenameResult.Failed
            }
        }
    }

    /**
     * Moves [songs] with their CUE sheets, covers and lyrics into the existing folder [destDir]; all or nothing.
     * [onProgress] gets the songs moved so far and their number.
     */
    suspend fun move(
        songs: List<Song>, destDir: String, context: FileOpContext, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): MoveResult {
        FileOpGuard.check(songs.map { it.filePath }, context)?.let { return MoveResult.Refused(it) }
        if (songs.any { CueVirtualSongs.isVirtual(it.id) }) return MoveResult.Refused(Refusal.VirtualTrack)
        val plan = when (val r = MovePlanner.plan(songs.map { it.filePath }, destDir, fs)) {
            is MovePlanResult.Refused -> return MoveResult.Problem(r.problem)
            is MovePlanResult.Ready -> r.plan
        }
        return withContext(NonCancellable) {
            val id = Random.nextLong().toULong().toString(16)
            if (!journal.save(id, plan)) return@withContext MoveResult.Failed
            val outcome = MoveExecutor.runWithRollback(plan, fs) { onProgress(it, plan.songs.size) }
            if (outcome != null) {
                try {
                    remapper.remap(outcome.oldToNew)
                    journal.remove(id)
                    return@withContext MoveResult.Done(outcome.oldToNew)
                } catch (_: Exception) {
                    MoveExecutor.undo(outcome.oldToNew, fs, outcome.originalCueTexts)
                }
            }
            // Everything should be back in its place. A file that could not return takes its data along.
            settle(id, plan)?.takeIf { it.oldToNew.isNotEmpty() } ?: MoveResult.Failed
        }
    }

    /**
     * Settles the moves that the end of the app cut off (D-136): songs already in the new folder get their favorites,
     * playlist places, ratings and play counts back, the others stay where they are. Never call it during a [move].
     */
    suspend fun settleMoves(): List<MoveResult.Partial> = withContext(NonCancellable) {
        journal.pending().mapNotNull { (id, plan) -> settle(id, plan) }
    }

    /** Null while a card is out, or when the database refused: the note stays, and the next start tries again. */
    private suspend fun settle(id: String, plan: MovePlan): MoveResult.Partial? {
        val settled = MoveRecovery.settle(plan, fs)
        try {
            if (settled.moved.isNotEmpty()) remapper.remap(settled.moved)
        } catch (_: Exception) {
            return null
        }
        if (settled.open != null) {
            journal.save(id, settled.open)
            return null
        }
        journal.remove(id)
        return MoveResult.Partial(settled.moved, settled.songsMoved, plan.songTotal)
    }

    /** Moves [songs] (with their CUE sheets and lyrics sidecars) to the app trash. Virtual CUE tracks are refused. */
    fun delete(songs: List<Song>, context: FileOpContext): DeleteResult {
        FileOpGuard.check(songs.map { it.filePath }, context)?.let { return DeleteResult.Refused(it) }
        if (songs.any { CueVirtualSongs.isVirtual(it.id) }) return DeleteResult.Refused(Refusal.VirtualTrack)
        val entries = mutableListOf<TrashEntry>()
        var failed = 0
        for (path in songs.map { it.filePath }.distinct()) {
            // Covers stay: they are usually shared with the rest of the folder. CUE sheets and same-name lyrics belong only to this file.
            val found = Sidecars.find(path, fs)
            val paths = listOf(path) + found.cues + found.lyrics
            val entry = trash.trash(paths)
            if (entry == null) failed++ else entries += entry
        }
        return if (failed == 0) DeleteResult.Done(entries) else DeleteResult.Partial(entries, failed)
    }

    /**
     * Brings [entry] back. When its path was taken meanwhile the file gets a ` (2)` suffix; the stored data is not
     * moved then, since it belongs to whatever file holds the original path now.
     */
    fun restore(entry: TrashEntry, context: FileOpContext): RestoreResult {
        if (!context.hasAccess || context.transferRunning) return RestoreResult.Failed
        return when (val r = trash.restore(entry.id)) {
            TrashStore.Restored.Missing -> RestoreResult.Missing
            TrashStore.Restored.Failed -> RestoreResult.Failed
            is TrashStore.Restored.Ok -> RestoreResult.Done(r.oldToNew)
        }
    }
}

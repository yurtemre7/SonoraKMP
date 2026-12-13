package de.yurtemre.sonora.shared.fileops

import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.shared.model.Song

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
 * works through [FileOps] only and remaps the stored paths afterwards. The caller triggers the rescan.
 */
class FileActions(
    private val fs: FileOps,
    private val trash: TrashStore,
    private val remapper: PathRemapper,
) {
    suspend fun rename(song: Song, newBaseName: String, context: FileOpContext): RenameResult {
        FileOpGuard.check(listOf(song.filePath), context)?.let { return RenameResult.Refused(it) }
        if (CueVirtualSongs.isVirtual(song.id)) return RenameResult.Refused(Refusal.VirtualTrack)
        val plan = when (val r = RenamePlanner.plan(song.filePath, newBaseName, fs)) {
            is RenamePlanResult.Refused -> return RenameResult.Problem(r.problem)
            is RenamePlanResult.Ready -> r.plan
        }
        val outcome = RenameExecutor.runWithRollback(plan, fs) ?: return RenameResult.Failed
        try {
            remapper.remap(outcome.oldToNew)
        } catch (t: Throwable) {
            // The database could not follow: put the CUE texts and files back so path and file agree again.
            RenameExecutor.undo(outcome, fs)
            if (t is kotlinx.coroutines.CancellationException) throw t
            return RenameResult.Failed
        }
        return RenameResult.Done(outcome.oldToNew)
    }

    /** Moves [songs] with their CUE sheets, covers and lyrics into the existing folder [destDir]; all or nothing. */
    suspend fun move(songs: List<Song>, destDir: String, context: FileOpContext): MoveResult {
        FileOpGuard.check(songs.map { it.filePath }, context)?.let { return MoveResult.Refused(it) }
        if (songs.any { CueVirtualSongs.isVirtual(it.id) }) return MoveResult.Refused(Refusal.VirtualTrack)
        val plan = when (val r = MovePlanner.plan(songs.map { it.filePath }, destDir, fs)) {
            is MovePlanResult.Refused -> return MoveResult.Problem(r.problem)
            is MovePlanResult.Ready -> r.plan
        }
        val outcome = MoveExecutor.runWithRollback(plan, fs) ?: return MoveResult.Failed
        try {
            remapper.remap(outcome.oldToNew)
        } catch (t: Throwable) {
            MoveExecutor.undo(outcome.oldToNew, fs, outcome.originalCueTexts)
            if (t is kotlinx.coroutines.CancellationException) throw t
            return MoveResult.Failed
        }
        return MoveResult.Done(outcome.oldToNew)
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

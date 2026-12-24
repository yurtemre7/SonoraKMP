package de.yurtemre.sonora.shared.fileops

import de.yurtemre.sonora.shared.library.FolderBrowser
import kotlinx.serialization.Serializable

@Serializable
data class MoveStep(val from: String, val to: String)

/** A CUE sheet (at its final path) whose `FILE` line must follow an audio file that got another name on the way. */
@Serializable
data class CueFix(val cuePath: String, val oldAudioName: String, val newAudioName: String)

@Serializable
data class MovePlan(
    val steps: List<MoveStep>,
    val cueFixes: List<CueFix>,
    /** The audio files among [steps], by the path they come from: what the user counts. */
    val songs: Set<String> = emptySet(),
    /** Songs of the same move that were settled before (see [MoveRecovery]); [steps] no longer lists them. */
    val songsMovedBefore: Int = 0,
    val songsLeftBefore: Int = 0,
)

enum class MoveProblem { SameFolder, DestinationMissing, SourceMissing }

sealed interface MovePlanResult {
    data class Ready(val plan: MovePlan) : MovePlanResult
    data class Refused(val problem: MoveProblem) : MovePlanResult
}

/**
 * Plans moving audio files into one existing folder, files only. The `.cue` sheets that refer to a file and its
 * same-name covers go with it; `folder.jpg` and friends go only when no other audio file stays behind. Nothing is
 * overwritten: a taken name gets ` (2)`, and sidecars that carried the audio's name follow its new name.
 */
object MovePlanner {
    fun plan(audioPaths: List<String>, destDir: String, fs: FileOps): MovePlanResult {
        val dest = FolderBrowser.normalize(destDir)
        if (dest.isEmpty() || !fs.exists(dest)) return MovePlanResult.Refused(MoveProblem.DestinationMissing)
        val audios = audioPaths.map(FolderBrowser::normalize).distinct().filter { FileNaming.parent(it) != dest }
        if (audios.isEmpty()) return MovePlanResult.Refused(MoveProblem.SameFolder)
        if (audios.any { !fs.exists(it) }) return MovePlanResult.Refused(MoveProblem.SourceMissing)

        val moving = audios.toSet()
        val taken = mutableSetOf<String>()
        fun free(path: String) = FileNaming.uniquePath(path) { fs.exists(it) || it in taken }.also { taken += it }

        val steps = mutableListOf<MoveStep>()
        val fixes = mutableListOf<CueFix>()
        val movedTo = mutableMapOf<String, String>()
        for (audio in audios) {
            val target = free(FileNaming.join(dest, FileNaming.fileName(audio)))
            steps += MoveStep(audio, target)
            movedTo[audio] = target
            val oldBase = FileNaming.baseName(audio)
            val newBase = FileNaming.baseName(target)
            val found = Sidecars.find(audio, fs, includeFolderCovers = true, alsoMoving = moving)
            for (side in found.all) {
                val sideTarget = movedTo[side] ?: run {
                    val sameBase = FileNaming.baseName(side).equals(oldBase, ignoreCase = true)
                    val wanted = if (sameBase) newBase + FileNaming.extension(side) else FileNaming.fileName(side)
                    free(FileNaming.join(dest, wanted)).also { steps += MoveStep(side, it); movedTo[side] = it }
                }
                if (side in found.cues && FileNaming.fileName(target) != FileNaming.fileName(audio)) {
                    fixes += CueFix(sideTarget, FileNaming.fileName(audio), FileNaming.fileName(target))
                }
            }
        }
        return MovePlanResult.Ready(MovePlan(steps, fixes, moving))
    }
}

/** Runs a [MovePlan] with [FileMover] (copy, verify, delete original last across volumes); any failure undoes it. */
object MoveExecutor {
    data class Outcome(
        val oldToNew: Map<String, String>,
        /** Rewritten CUE paths (at their final path) mapped to their original text before moving. */
        val originalCueTexts: Map<String, String>,
    )

    /** Runs [plan] and returns both the path map and original CUE texts for downstream rollback; null on failure. */
    fun runWithRollback(plan: MovePlan, fs: FileOps, onSongsDone: (Int) -> Unit = {}): Outcome? {
        val done = mutableListOf<MoveStep>()
        var songs = 0
        onSongsDone(songs)
        for (step in plan.steps) {
            if (FileMover.move(step.from, step.to, fs) !is FileMover.Result.Moved) {
                rollback(done, emptyMap(), fs)
                return null
            }
            done += step
            if (step.from in plan.songs) onSongsDone(++songs)
        }
        val originals = LinkedHashMap<String, String>()
        for (fix in plan.cueFixes) {
            val text = fs.readText(fix.cuePath) ?: continue
            val rewritten = Sidecars.rewriteFileName(text, fix.oldAudioName, fix.newAudioName)
            if (rewritten == text) continue
            if (fix.cuePath !in originals) originals[fix.cuePath] = text
            if (!fs.writeText(fix.cuePath, rewritten)) {
                rollback(done, originals, fs)
                return null
            }
        }
        return Outcome(done.associate { it.from to it.to }, originals)
    }

    /** Old path to new path of every moved file; null when something failed (everything is back where it was). */
    fun run(plan: MovePlan, fs: FileOps): Map<String, String>? = runWithRollback(plan, fs)?.oldToNew

    fun undo(moved: Map<String, String>, fs: FileOps, originalCueTexts: Map<String, String> = emptyMap()) {
        originalCueTexts.forEach { (path, text) -> fs.writeText(path, text) }
        moved.entries.reversed().forEach { (from, to) -> FileMover.move(to, from, fs) }
    }

    private fun rollback(done: List<MoveStep>, originalTexts: Map<String, String>, fs: FileOps) {
        originalTexts.forEach { (path, text) -> fs.writeText(path, text) }
        done.asReversed().forEach { FileMover.move(it.to, it.from, fs) }
    }
}

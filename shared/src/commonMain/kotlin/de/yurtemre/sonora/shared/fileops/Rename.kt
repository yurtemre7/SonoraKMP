package de.yurtemre.sonora.shared.fileops

/** One rename: the audio file, a CUE sheet or a cover that goes with it. */
data class RenameStep(val from: String, val to: String)

/** What a rename will do. [cues] are the CUE sheets (at their final path) whose `FILE` lines name the audio file. */
data class RenamePlan(
    val steps: List<RenameStep>,
    val cues: List<String>,
    val oldAudioName: String,
    val newAudioName: String,
)

enum class RenameProblem { InvalidName, Unchanged, SourceMissing, TargetExists }

sealed interface RenamePlanResult {
    data class Ready(val plan: RenamePlan) : RenamePlanResult
    data class Refused(val problem: RenameProblem) : RenamePlanResult
}

/** Plans a same-folder rename of an audio file (files only, never folders) with the sidecars that bear its name. */
object RenamePlanner {
    /** [newBaseName] is the name without extension; the extension of [audioPath] is kept. */
    fun plan(audioPath: String, newBaseName: String, fs: FileOps): RenamePlanResult {
        if (FileNaming.check(newBaseName) != FileNaming.NameCheck.Ok) return RenamePlanResult.Refused(RenameProblem.InvalidName)
        if (!fs.exists(audioPath)) return RenamePlanResult.Refused(RenameProblem.SourceMissing)
        val dir = FileNaming.parent(audioPath)
        val oldBase = FileNaming.baseName(audioPath)
        val newBase = newBaseName.trim()
        val ext = FileNaming.extension(audioPath)
        if (newBase == oldBase) return RenamePlanResult.Refused(RenameProblem.Unchanged)
        val newAudio = FileNaming.join(dir, newBase + ext)
        // A name that differs only in letter case is a valid rename (the file system may report the old file as
        // existing under the new name); any other existing file is never overwritten.
        if (!newAudio.equals(audioPath, ignoreCase = true) && fs.exists(newAudio)) return RenamePlanResult.Refused(RenameProblem.TargetExists)

        val steps = mutableListOf(RenameStep(audioPath, newAudio))
        val found = Sidecars.find(audioPath, fs)
        val cuesAfter = mutableListOf<String>()
        for (sidecar in found.all) {
            val sidecarBase = FileNaming.baseName(sidecar)
            // Only sidecars named like the audio file are renamed with it; a differently named CUE just gets its
            // FILE line rewritten.
            if (sidecarBase.equals(oldBase, ignoreCase = true)) {
                val target = FileNaming.join(dir, newBase + FileNaming.extension(sidecar))
                if (!target.equals(sidecar, ignoreCase = true) && fs.exists(target)) return RenamePlanResult.Refused(RenameProblem.TargetExists)
                steps += RenameStep(sidecar, target)
                if (sidecar in found.cues) cuesAfter += target
            } else if (sidecar in found.cues) {
                cuesAfter += sidecar
            }
        }
        return RenamePlanResult.Ready(RenamePlan(steps, cuesAfter, FileNaming.fileName(audioPath), FileNaming.fileName(newAudio)))
    }
}

/** Runs a [RenamePlan]; any failure puts every file and CUE text back. */
object RenameExecutor {
    data class Outcome(
        val oldToNew: Map<String, String>,
        /** Rewritten CUE paths (at their final path) mapped to their original text before renaming. */
        val originalCueTexts: Map<String, String>,
    )

    /** Runs [plan] and returns both the path map and original CUE texts for downstream rollback; null on failure. */
    fun runWithRollback(plan: RenamePlan, fs: FileOps): Outcome? {
        val done = mutableListOf<RenameStep>()
        for (step in plan.steps) {
            if ((!step.to.equals(step.from, ignoreCase = true) && fs.exists(step.to)) || !fs.rename(step.from, step.to)) {
                rollback(done, emptyMap(), fs)
                return null
            }
            done += step
        }
        val originals = LinkedHashMap<String, String>()
        for (cue in plan.cues) {
            val text = fs.readText(cue) ?: continue
            val rewritten = Sidecars.rewriteFileName(text, plan.oldAudioName, plan.newAudioName)
            if (rewritten == text) continue
            if (cue !in originals) originals[cue] = text
            if (!fs.writeText(cue, rewritten)) {
                rollback(done, originals, fs)
                return null
            }
        }
        return Outcome(done.associate { it.from to it.to }, originals)
    }

    /** Old path to new path of every renamed file on success; null when something failed (nothing changed). */
    fun run(plan: RenamePlan, fs: FileOps): Map<String, String>? = runWithRollback(plan, fs)?.oldToNew

    fun undo(outcome: Outcome, fs: FileOps) {
        outcome.originalCueTexts.forEach { (path, text) -> fs.writeText(path, text) }
        outcome.oldToNew.entries.reversed().forEach { (from, to) -> fs.rename(to, from) }
    }

    private fun rollback(done: List<RenameStep>, originalTexts: Map<String, String>, fs: FileOps) {
        originalTexts.forEach { (path, text) -> fs.writeText(path, text) }
        done.asReversed().forEach { fs.rename(it.to, it.from) }
    }
}

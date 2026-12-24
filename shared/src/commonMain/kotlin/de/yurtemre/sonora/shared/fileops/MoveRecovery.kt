package de.yurtemre.sonora.shared.fileops

/**
 * Notes of moves in progress, kept where they survive the end of the app (D-136). A plan is saved before its first file
 * moves and removed once the database knows where every file went, so a note found at the next start means that the app
 * was closed in between.
 */
interface MoveJournal {
    /** Saves or replaces the note; false when it could not be written. */
    fun save(id: String, plan: MovePlan): Boolean
    fun remove(id: String)

    /** Notes that are still there, by id. */
    fun pending(): Map<String, MovePlan>

    /** Keeps nothing (tests that end no move early). */
    object None : MoveJournal {
        override fun save(id: String, plan: MovePlan) = true
        override fun remove(id: String) = Unit
        override fun pending() = emptyMap<String, MovePlan>()
    }
}

/**
 * Finds out from the files alone how far a [MovePlan] got. It finishes the one file that was in between and starts no
 * other: files that had not been moved stay where they are.
 */
object MoveRecovery {
    /** [moved]: old to new path of every file at its destination. [open]: what can't be told yet (a card is out), or null. */
    data class Settled(val moved: Map<String, String>, val open: MovePlan?, val songsMoved: Int)

    fun settle(plan: MovePlan, fs: FileOps): Settled {
        val moved = LinkedHashMap<String, String>()
        val open = mutableListOf<MoveStep>()
        for (step in plan.steps) {
            // Copies cut off on the way there, or on the way back.
            for (part in listOf(FileMover.partOf(step.to), FileMover.partOf(step.from))) if (fs.exists(part)) fs.delete(part)
            when {
                fs.exists(step.from) -> if (fs.exists(step.to) && finish(step, fs)) moved[step.from] = step.to
                fs.exists(step.to) -> moved[step.from] = step.to
                !fs.exists(FileNaming.parent(step.from)) || !fs.exists(FileNaming.parent(step.to)) -> open += step
            }
        }
        val arrived = moved.values.toSet()
        for (fix in plan.cueFixes) {
            if (fix.cuePath !in arrived) continue
            val text = fs.readText(fix.cuePath) ?: continue
            val rewritten = Sidecars.rewriteFileName(text, fix.oldAudioName, fix.newAudioName)
            if (rewritten != text) fs.writeText(fix.cuePath, rewritten)
        }
        val songsMoved = plan.songsMovedBefore + moved.keys.count { it in plan.songs }
        val openSongs = open.mapTo(LinkedHashSet()) { it.from }.intersect(plan.songs)
        val rest = if (open.isEmpty()) null else MovePlan(
            open, plan.cueFixes, openSongs, songsMoved,
            songsLeftBefore = plan.songsMovedBefore + plan.songsLeftBefore + plan.songs.size - songsMoved - openSongs.size,
        )
        return Settled(moved, rest, songsMoved)
    }

    /** The app ended after the copy and before the original was deleted. Only an exact copy lets the original go. */
    private fun finish(step: MoveStep, fs: FileOps): Boolean =
        !step.from.equals(step.to, ignoreCase = true) && FileMover.sameContent(step.from, step.to, fs) && fs.delete(step.from)

    /** How many songs the user asked to move. */
    val MovePlan.songTotal: Int get() = songs.size + songsMovedBefore + songsLeftBefore
}

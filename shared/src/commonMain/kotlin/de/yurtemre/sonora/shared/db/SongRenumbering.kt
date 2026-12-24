package de.yurtemre.sonora.shared.db

/**
 * Which id everything stored for a song belongs under, given the library as it is now (D-49, D-136). The file path
 * names the song; ids do not, since Android hands them out again when it rebuilds its media index.
 */
class SongRenumbering(library: List<SongPathRow>) {
    private val pathById = library.associate { it.id to it.filePath }
    private val idByPath = library.associate { it.filePath to it.id }

    /**
     * The id for data stored under [id] for the file [path]. A file that is not in the library keeps its id, so its data
     * is found again when it returns, unless another song has that id now: then the data waits under [parkedId].
     */
    fun targetOf(id: Long, path: String): Long =
        idByPath[path] ?: if (id in pathById) parkedId(path) else id

    /**
     * Old id to current id for each of [ids] that changed; [owners] says which file an id stood for. A parked id needs no
     * owner: it is recognised once its file is back.
     */
    fun moves(ids: Collection<Long>, owners: Map<Long, String>): Map<Long, Long> {
        val parked by lazy { idByPath.entries.associate { (path, id) -> parkedId(path) to id } }
        return buildMap {
            for (id in ids) {
                val target = owners[id]?.let { targetOf(id, it) } ?: if (id in PARKED until TEMPORARY) parked[id] else null
                if (target != null && target != id) put(id, target)
            }
        }
    }

    /**
     * Old id to current id for every song of [before] (id to path) that has another one now, and for songs that came
     * back: what a list of ids kept outside the database (the play queue) needs to stay on the same songs.
     */
    fun changesSince(before: Map<Long, String>): Map<Long, Long> {
        val known = before.values.toHashSet()
        val returned = idByPath.filterKeys { it !in known }.entries.associate { (path, id) -> parkedId(path) to id }
        return returned + moves(before.keys, before)
    }

    companion object {
        private const val PARKED = 1L shl 61

        /**
         * Stable id for the data of an absent file whose own id was given away. Far above every MediaStore or scanner id,
         * and positive, since negative ids are CUE tracks.
         */
        fun parkedId(path: String): Long {
            var h = -3750763034362895579L // FNV-1a 64-bit offset basis
            for (c in path) h = (h xor c.code.toLong()) * 1099511628211L
            return PARKED or (h and (PARKED - 1))
        }

        /**
         * Applies [moves] (old id to new id) through [move], one UPDATE each, so that no id is filled before its own rows
         * have left: ids that are both vacated and taken go through a free temporary id first.
         */
        internal suspend fun inSafeOrder(moves: Map<Long, Long>, move: suspend (from: Long, to: Long) -> Unit) {
            val taken = moves.values.toHashSet()
            val overlapping = moves.keys.filter { it in taken }
            overlapping.forEachIndexed { i, old -> move(old, TEMPORARY + i) }
            for ((old, new) in moves) if (old !in taken) move(old, new)
            overlapping.forEachIndexed { i, old -> move(TEMPORARY + i, moves.getValue(old)) }
        }

        private const val TEMPORARY = 1L shl 62
    }
}

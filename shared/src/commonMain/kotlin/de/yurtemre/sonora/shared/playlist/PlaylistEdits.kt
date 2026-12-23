package de.yurtemre.sonora.shared.playlist

/** One entry of a playlist that may hold a song more than once: the [copy]-th (from 1) entry of [songId]. */
data class PlaylistCopy(val songId: Long, val copy: Int)

/**
 * Edits of a stored playlist asked for by a screen that may see only part of it: hidden songs and songs missing from the
 * library are stored but not shown (LIB-16), so what is on screen must never be written back as the whole playlist.
 */
object PlaylistEdits {
    /** Names each entry of [songIds]. A song is shown with all its copies or none, so the names also fit the stored list. */
    fun copies(songIds: List<Long>): List<PlaylistCopy> {
        val seen = HashMap<Long, Int>()
        return songIds.map { id ->
            val n = (seen[id] ?: 0) + 1
            seen[id] = n
            PlaylistCopy(id, n)
        }
    }

    /**
     * Puts the entries named by [order] in that order into the places they hold together; every other entry stays at its
     * index. Ids in [order] that are not stored are ignored, so the result is always a permutation of [stored].
     */
    fun <T> reorder(stored: List<T>, order: List<Long>, songIdOf: (T) -> Long): List<T> {
        val indexOf = copies(stored.map(songIdOf)).withIndex().associate { (i, copy) -> copy to i }
        val moved = copies(order).mapNotNull { indexOf[it] }
        val result = stored.toMutableList()
        moved.sorted().forEachIndexed { n, place -> result[place] = stored[moved[n]] }
        return result
    }

    /** [stored] without exactly the named [copies], and the removed entries with the index they had. */
    fun <T> remove(stored: List<T>, copies: Collection<PlaylistCopy>, songIdOf: (T) -> Long): Pair<List<T>, List<Pair<Int, T>>> {
        val drop = copies.toSet()
        val names = copies(stored.map(songIdOf))
        val (gone, kept) = stored.withIndex().partition { names[it.index] in drop }
        return kept.map { it.value } to gone.map { it.index to it.value }
    }

    /** Inverse of [remove]: puts [removed] back at their index, or at the end when [stored] is shorter by now. */
    fun <T> restore(stored: List<T>, removed: List<Pair<Int, T>>): List<T> {
        val result = stored.toMutableList()
        removed.sortedBy { it.first }.forEach { (at, entry) -> result.add(at.coerceAtMost(result.size), entry) }
        return result
    }
}

package de.yurtemre.sonora.shared.playlist

import kotlin.test.Test
import kotlin.test.assertEquals

class PlaylistEditsTest {
    private fun reorder(stored: List<Long>, visible: List<Long>) = PlaylistEdits.reorder(stored, visible) { it }

    @Test fun reorderOfEverythingIsTheNewOrder() =
        assertEquals(listOf(3L, 1, 2), reorder(listOf(1, 2, 3), listOf(3, 1, 2)))

    @Test fun hiddenSongsKeepTheirPlace() {
        assertEquals(listOf(9L, 3, 8, 1, 2), reorder(listOf(9, 1, 8, 2, 3), listOf(3, 1, 2)))
        assertEquals(listOf(2L, 1, 9), reorder(listOf(1, 2, 9), listOf(2, 1)))
    }

    @Test fun repeatedSongsAreAllKept() {
        assertEquals(listOf(5L, 5, 9, 7), reorder(listOf(5, 7, 9, 5), listOf(5, 5, 7)))
        assertEquals(listOf(9L, 7, 9, 1), reorder(listOf(9, 1, 9, 7), listOf(7, 1)))
    }

    @Test fun aStaleOrderNeitherAddsNorDropsSongs() {
        // 4 was added and 2 was removed since the screen read the playlist.
        assertEquals(listOf(3L, 1, 4), reorder(listOf(1, 3, 4), listOf(3, 2, 1)))
        assertEquals(listOf(2L, 1), reorder(listOf(1, 2), listOf(2, 2, 1)))
    }

    @Test fun removeTakesTheNamedCopiesOnly() {
        val (kept, removed) = PlaylistEdits.remove(listOf(5L, 7, 5, 9, 5), listOf(PlaylistCopy(5, 2), PlaylistCopy(9, 1), PlaylistCopy(7, 3))) { it }
        assertEquals(listOf(5L, 7, 5), kept)
        assertEquals(listOf(2 to 5L, 3 to 9L), removed)
    }

    @Test fun restoreIsTheInverseOfRemove() {
        val stored = listOf(5L, 7, 5, 9, 5)
        val (kept, removed) = PlaylistEdits.remove(stored, listOf(PlaylistCopy(5, 1), PlaylistCopy(5, 3))) { it }
        assertEquals(stored, PlaylistEdits.restore(kept, removed))
        assertEquals(listOf(5L, 5), PlaylistEdits.restore(emptyList(), removed)) // shorter by now: append
    }

    @Test fun copiesAreNumberedPerSong() =
        assertEquals(listOf(PlaylistCopy(5, 1), PlaylistCopy(7, 1), PlaylistCopy(5, 2)), PlaylistEdits.copies(listOf(5, 7, 5)))
}

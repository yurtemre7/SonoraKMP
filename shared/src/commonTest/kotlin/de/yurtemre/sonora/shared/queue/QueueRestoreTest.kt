package de.yurtemre.sonora.shared.queue

import de.yurtemre.sonora.shared.model.QueueState
import de.yurtemre.sonora.shared.settings.SavedPlaybackState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class QueueRestoreTest {
    private fun saved(song: Long, queue: List<Long>, original: List<Long> = queue, shuffled: Boolean = false, index: Int? = null) =
        SavedPlaybackState(song, queue, original, 0, shuffled, index)

    private fun restore(saved: SavedPlaybackState, known: Set<Long> = (1L..9L).toSet()) = QueueState().restored(saved, known)
    private fun QueueState.ids() = entries.map { it.songId }

    @Test fun keepsTheOrderSortedByHand() {
        val q = restore(saved(1, listOf(3, 1, 2), original = listOf(1, 2, 3)))
        assertEquals(listOf(3L, 1L, 2L), q.ids())
        assertEquals(1, q.currentIndex)
        assertFalse(q.isShuffled)
    }

    @Test fun aShuffledQueueCanStillBeUnshuffled() {
        val q = restore(saved(3, listOf(3, 1, 2), original = listOf(1, 2, 3), shuffled = true))
        assertTrue(q.isShuffled)
        val off = q.shuffleOff()
        assertEquals(listOf(1L, 2L, 3L), off.ids())
        assertEquals(3L, off.currentEntry?.songId)
    }

    @Test fun findsTheRightOneOfTwoEqualSongs() {
        assertEquals(2, restore(saved(1, listOf(1, 2, 1), index = 2)).currentIndex)
        assertEquals(0, restore(saved(1, listOf(1, 2, 1))).currentIndex, "saved by an older version")
    }

    @Test fun songsThatAreGoneMoveTheIndex() {
        val q = restore(saved(1, listOf(1, 2, 3, 1), index = 3), known = setOf(1, 3))
        assertEquals(listOf(1L, 3L, 1L), q.ids())
        assertEquals(2, q.currentIndex)
    }

    @Test fun anIndexThatDoesNotFitTheSongIsIgnored() {
        assertEquals(1, restore(saved(2, listOf(1, 2, 3), index = 0)).currentIndex)
        assertEquals(1, restore(saved(2, listOf(1, 2, 3), index = 7)).currentIndex)
    }

    @Test fun withoutAQueueItIsTheSongAlone() {
        assertEquals(listOf(5L), restore(saved(5, emptyList())).ids())
    }

    @Test fun everyEntryHasItsOwnUid() {
        val q = restore(saved(1, listOf(1, 2, 1, 4), original = listOf(1, 2)))
        assertEquals(4, q.entries.map { it.uid }.toSet().size)
        assertTrue(q.entries.all { it.uid < q.nextUid })
    }
}

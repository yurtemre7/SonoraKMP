package de.yurtemre.sonora.shared.queue

import de.yurtemre.sonora.shared.model.QueueState
import kotlin.test.Test
import kotlin.test.assertEquals

class QueueClearUpcomingTest {
    @Test
    fun clearUpcoming_keepsHistoryAndCurrentAndDropsLaterEntries() {
        val loaded = QueueState().load(listOf(10L, 20L, 30L, 40L), startSongId = 20L)
        val cleared = loaded.clearUpcoming()
        assertEquals(listOf(10L, 20L), cleared.entries.map { it.songId })
        assertEquals(listOf(10L, 20L), cleared.original.map { it.songId })
        assertEquals(1, cleared.currentIndex)
    }

    @Test
    fun clearUpcoming_isNoOpWhenAlreadyAtEndOrEmpty() {
        val atEnd = QueueState().load(listOf(10L, 20L), startSongId = 20L)
        assertEquals(atEnd, atEnd.clearUpcoming())
        val empty = QueueState()
        assertEquals(empty, empty.clearUpcoming())
    }
}

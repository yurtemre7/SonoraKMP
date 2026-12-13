package de.yurtemre.sonora.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals

class SongSwipeActionTest {
    @Test
    fun fromStorage_roundTripsEveryEntry() {
        SongSwipeAction.entries.forEach { action ->
            assertEquals(action, SongSwipeAction.fromStorage(action.storageName, SongSwipeAction.Off))
        }
    }

    @Test
    fun fromStorage_fallsBackToDefaultOnUnknownOrNull() {
        assertEquals(SongSwipeAction.PlayNext, SongSwipeAction.fromStorage(null, SongSwipeAction.PlayNext))
        assertEquals(SongSwipeAction.AddToQueue, SongSwipeAction.fromStorage("unknown", SongSwipeAction.AddToQueue))
    }
}

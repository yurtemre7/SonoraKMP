package de.yurtemre.sonora.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals

class NowPlayingStyleTest {
    @Test
    fun everyStyleRoundTripsThroughItsStorageName() {
        for (style in NowPlayingStyle.entries) assertEquals(style, NowPlayingStyle.fromStorage(style.storageName))
    }

    @Test
    fun storageNamesAreStableAndNewStylesAreAppended() {
        assertEquals(
            listOf("modern", "vinyl", "minimalist", "poster", "cinema", "gallery", "magazine", "spotlight", "split_tone", "polaroid"),
            NowPlayingStyle.entries.map { it.storageName },
        )
    }

    @Test
    fun unknownOrMissingFallsBackToModern() {
        assertEquals(NowPlayingStyle.Modern, NowPlayingStyle.fromStorage(null))
        assertEquals(NowPlayingStyle.Modern, NowPlayingStyle.fromStorage("nope"))
    }
}

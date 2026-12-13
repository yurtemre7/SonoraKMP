package de.yurtemre.sonora.shared.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals

class LyricsOffsetTest {
    @Test
    fun adjustedAndSeekPositionsAreInverses() {
        assertEquals(10_500L, LyricsOffset.adjustedPosition(10_000L, 500L))
        assertEquals(10_000L, LyricsOffset.seekPositionForLine(10_500L, 500L))
        assertEquals(0L, LyricsOffset.adjustedPosition(200L, -1_000L))
    }

    @Test
    fun formatTenths_formatsPositiveNegativeAndZero() {
        assertEquals("0.0", LyricsOffset.formatTenths(0L))
        assertEquals("+0.5", LyricsOffset.formatTenths(500L))
        assertEquals("−1.2", LyricsOffset.formatTenths(-1_200L))
    }

    @Test
    fun mapSerialization_roundTripsAndDropsZeroEntries() {
        val raw = LyricsOffset.serializeMap(mapOf("/a.flac" to 500L, "/b.mp3" to 0L, "/c.ogg" to -1200L))
        assertEquals(mapOf("/a.flac" to 500L, "/c.ogg" to -1200L), LyricsOffset.parseMap(raw))
    }
}

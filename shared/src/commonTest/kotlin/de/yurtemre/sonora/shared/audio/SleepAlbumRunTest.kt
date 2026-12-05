package de.yurtemre.sonora.shared.audio

import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals

class SleepAlbumRunTest {
    private fun song(id: Long, album: String, albumId: Long? = null, artist: String = "A", albumArtist: String? = null) =
        Song(id = id, title = "t$id", artist = artist, album = album, durationMs = 1000, filePath = "/$id", albumId = albumId, albumArtist = albumArtist)

    @Test
    fun countsRestOfContiguousAlbumRun() {
        val q = listOf(song(1, "X", 1), song(2, "X", 1), song(3, "X", 1), song(4, "Y", 2))
        assertEquals(3, SleepAlbumRun.songsLeft(q, 0))
        assertEquals(2, SleepAlbumRun.songsLeft(q, 1))
        assertEquals(1, SleepAlbumRun.songsLeft(q, 2))
        assertEquals(1, SleepAlbumRun.songsLeft(q, 3))
    }

    @Test
    fun stopsWhenQueueLeavesTheAlbumEvenIfItReturns() {
        val q = listOf(song(1, "X", 1), song(2, "X", 1), song(3, "Y", 2), song(4, "X", 1))
        assertEquals(2, SleepAlbumRun.songsLeft(q, 0))
    }

    @Test
    fun fallsBackToTitleAndAlbumArtistWithoutAlbumId() {
        val q = listOf(song(1, "Best Of", albumArtist = "Z"), song(2, "best of", albumArtist = "z"), song(3, "Best Of", albumArtist = "Other"))
        assertEquals(2, SleepAlbumRun.songsLeft(q, 0))
    }

    @Test
    fun noAlbumOrBadIndexIsZero() {
        val q = listOf(song(1, ""), song(2, ""))
        assertEquals(0, SleepAlbumRun.songsLeft(q, 0))
        assertEquals(0, SleepAlbumRun.songsLeft(q, -1))
        assertEquals(0, SleepAlbumRun.songsLeft(q, 5))
        assertEquals(0, SleepAlbumRun.songsLeft(emptyList(), 0))
    }
}

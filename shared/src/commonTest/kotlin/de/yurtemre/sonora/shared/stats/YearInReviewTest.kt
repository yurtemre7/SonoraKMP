package de.yurtemre.sonora.shared.stats

import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.PlayEventRecord
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class YearInReviewTest {
    private val utc = TimeZone.UTC

    private fun song(id: Long, artist: String, album: String) = Song(
        id = id,
        title = "Song $id",
        artist = artist,
        album = album,
        durationMs = 200_000L,
        filePath = "/music/$id.flac",
    )

    private fun event(id: Long, songId: Long, month: Int, day: Int, hour: Int, playedMs: Long = 180_000L): PlayEventRecord {
        val start = LocalDateTime(2026, month, day, hour, 0, 0).toInstant(utc).toEpochMilliseconds()
        return PlayEventRecord(id, songId, start, start + playedMs, playedMs, playedMs, 0)
    }

    @Test
    fun compute_aggregatesTopSongsArtistsAlbumPeakHourAndDays() {
        val songs = mapOf(
            1L to song(1L, "Artist A", "Album One"),
            2L to song(2L, "Artist A", "Album One"),
            3L to song(3L, "Artist B", "Album Two"),
        )
        val events = listOf(
            event(1, 1L, 2, 10, 21),
            event(2, 1L, 2, 10, 21),
            event(3, 2L, 3, 15, 21),
            event(4, 3L, 4, 20, 9),
        )
        val summary = YearInReview.compute(2026, events, songs, utc)
        assertEquals(4, summary.totalPlays)
        assertEquals(720_000L, summary.totalListenMs)
        assertEquals(3, summary.uniqueSongs)
        assertEquals(2, summary.uniqueArtists)
        assertEquals(3, summary.activeDays)
        assertEquals(21, summary.peakHour)
        assertEquals(1L to 2, summary.topSongs.first().let { it.first.id to it.second })
        assertEquals("Artist A" to 3, summary.topArtists.first())
        assertEquals("Album One" to 3, summary.topAlbum)
    }

    @Test
    fun compute_handlesEmptyEvents() {
        val summary = YearInReview.compute(2026, emptyList(), emptyMap(), utc)
        assertTrue(summary.isEmpty)
    }
}

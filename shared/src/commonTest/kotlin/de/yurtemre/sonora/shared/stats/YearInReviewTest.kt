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

    private fun song(id: Long, artist: String, album: String, albumArtist: String? = null) = Song(
        id = id,
        title = "Song $id",
        artist = artist,
        album = album,
        durationMs = 200_000L,
        filePath = "/music/$id.flac",
        albumArtist = albumArtist,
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
    fun compute_topAlbumDoesNotMergeSameTitleAcrossArtists() {
        val songs = mapOf(
            1L to song(1L, "Artist A", "Greatest Hits"),
            2L to song(2L, "Artist B", "Greatest Hits"),
            3L to song(3L, "Artist C", "Real Album"),
        )
        val events = listOf(
            event(1, 1L, 1, 1, 10), event(2, 1L, 1, 2, 10),
            event(3, 2L, 2, 1, 10), event(4, 2L, 2, 2, 10),
            event(5, 3L, 3, 1, 10), event(6, 3L, 3, 2, 10), event(7, 3L, 3, 3, 10),
        )
        assertEquals("Real Album" to 3, YearInReview.compute(2026, events, songs, utc).topAlbum)
    }

    @Test
    fun compute_topAlbumMergesCompilationByAlbumArtist() {
        // Per-track artists differ, but the shared album-artist tag makes it one album, as in AlbumGrouper.
        val songs = mapOf(
            1L to song(1L, "Artist A", "Compilation", albumArtist = "Various Artists"),
            2L to song(2L, "Artist B", "compilation", albumArtist = "Various Artists"),
            3L to song(3L, "Artist C", "Real Album"),
        )
        val events = listOf(
            event(1, 1L, 1, 1, 10), event(2, 2L, 1, 2, 10),
            event(3, 3L, 2, 1, 10),
        )
        assertEquals("Compilation" to 2, YearInReview.compute(2026, events, songs, utc).topAlbum)
    }

    @Test
    fun compute_handlesEmptyEvents() {
        val summary = YearInReview.compute(2026, emptyList(), emptyMap(), utc)
        assertTrue(summary.isEmpty)
    }

    /** Statistics counts a song once 80 % were heard; the review counts the same way. */
    @Test
    fun compute_countsOnlyPlaysHeardLongEnough() {
        val songs = mapOf(1L to song(1L, "Artist A", "Album One"), 2L to song(2L, "Artist B", "Album Two"))
        val skips = (1L..5L).map { event(it, 1L, 5, it.toInt(), 8, playedMs = 1_000L).copy(reason = PlayEndReason.Skipped.code) }
        val events = skips + event(6, 2L, 6, 1, 21) +
            event(7, 2L, 6, 1, 22, playedMs = 165_000L).copy(reason = PlayEndReason.Skipped.code) + // skipped in the outro
            event(8, 1L, 6, 2, 9, playedMs = 20_000L).copy(endPositionMs = 200_000L) // the end of a song resumed near its end
        val s = YearInReview.compute(2026, events, songs, utc)
        assertEquals(2, s.totalPlays)
        assertEquals(listOf(2L to 2), s.topSongs.map { it.first.id to it.second })
        assertEquals(listOf("Artist B" to 2), s.topArtists)
        assertEquals("Album Two" to 2, s.topAlbum)
        assertEquals(1, s.uniqueSongs)
        assertEquals(1, s.uniqueArtists)
        assertEquals(events.sumOf { it.playedMs }, s.totalListenMs, "all listening time counts")
        assertEquals(7, s.activeDays, "days with listening, as in the diary")
    }
}

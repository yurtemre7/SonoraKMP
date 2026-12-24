package de.yurtemre.sonora.shared.stats

import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.library.ArtistParser
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.PlayEventRecord
import kotlin.time.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/**
 * 100% offline annual listening summary derived from local `play_events`. Plays, songs and artists count what was played
 * ([ListeningDiary.plays]); the listening time and the active days count everything heard.
 */
data class YearReviewSummary(
    val year: Int,
    val totalPlays: Int,
    val totalListenMs: Long,
    val uniqueSongs: Int,
    val uniqueArtists: Int,
    val topSongs: List<Pair<Song, Int>>,
    val topArtists: List<Pair<String, Int>>,
    val topAlbum: Pair<String, Int>?,
    val peakHour: Int?,
    val activeDays: Int,
) {
    val isEmpty: Boolean get() = totalPlays == 0
}

object YearInReview {
    fun yearBoundsMs(year: Int, zone: TimeZone): Pair<Long, Long> {
        val start = LocalDateTime(year, 1, 1, 0, 0, 0).toInstant(zone).toEpochMilliseconds()
        val end = LocalDateTime(year + 1, 1, 1, 0, 0, 0).toInstant(zone).toEpochMilliseconds()
        return start to end
    }

    fun compute(
        year: Int,
        events: List<PlayEventRecord>,
        songsById: Map<Long, Song>,
        zone: TimeZone,
        topLimit: Int = 5,
    ): YearReviewSummary {
        if (events.isEmpty()) {
            return YearReviewSummary(year, 0, 0L, 0, 0, emptyList(), emptyList(), null, null, 0)
        }
        val songCounts = HashMap<Long, Int>()
        val artistCounts = HashMap<String, Int>()
        // Keyed like AlbumGrouper.build: (album name, album artist), so same-titled albums by different
        // artists ("Greatest Hits", "Live", ...) never merge into one count. Value keeps the display name.
        val albumCounts = LinkedHashMap<Pair<String, String>, Pair<String, Int>>()
        val hourCounts = IntArray(24)
        val days = HashSet<Int>()
        var totalMs = 0L

        for (e in events) {
            if (e.playedMs <= 0) continue
            totalMs += e.playedMs
            days.add(Instant.fromEpochMilliseconds(e.startedAtMs).toLocalDateTime(zone).dayOfYear)
        }
        val plays = ListeningDiary.plays(events) { songsById[it]?.durationMs }
        for (e in plays) {
            songCounts[e.songId] = (songCounts[e.songId] ?: 0) + 1
            val local = Instant.fromEpochMilliseconds(e.startedAtMs).toLocalDateTime(zone)
            hourCounts[local.hour]++
            val song = songsById[e.songId] ?: continue
            val primaryArtist = ArtistParser.parse(song.artist).firstOrNull()?.trim().orEmpty()
            if (primaryArtist.isNotEmpty()) {
                artistCounts[primaryArtist] = (artistCounts[primaryArtist] ?: 0) + 1
            }
            val album = song.album.trim()
            if (album.isNotEmpty()) {
                val key = album.lowercase() to AlbumGrouper.albumArtistOf(song).lowercase()
                val prev = albumCounts[key]
                albumCounts[key] = (prev?.first ?: album) to ((prev?.second ?: 0) + 1)
            }
        }

        val topSongs = songCounts.entries
            .sortedByDescending { it.value }
            .mapNotNull { (id, count) -> songsById[id]?.let { it to count } }
            .take(topLimit)
        val topArtists = artistCounts.entries
            .sortedByDescending { it.value }
            .map { it.key to it.value }
            .take(topLimit)
        val topAlbum = albumCounts.values.maxByOrNull { it.second }
        val peakHour = hourCounts.indices.maxByOrNull { hourCounts[it] }?.takeIf { hourCounts[it] > 0 }

        return YearReviewSummary(
            year = year,
            totalPlays = plays.size,
            totalListenMs = totalMs,
            uniqueSongs = songCounts.size,
            uniqueArtists = artistCounts.size,
            topSongs = topSongs,
            topArtists = topArtists,
            topAlbum = topAlbum,
            peakHour = peakHour,
            activeDays = days.size,
        )
    }
}

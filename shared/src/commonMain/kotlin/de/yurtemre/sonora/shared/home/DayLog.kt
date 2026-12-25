package de.yurtemre.sonora.shared.home

import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.PlayEventRecord
import de.yurtemre.sonora.shared.stats.AlbumPlaythroughs
import de.yurtemre.sonora.shared.stats.ListeningDiary
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

/**
 * One stretch of a day's listening: an album ([record] set) or a mixed run of songs. [songs] are in the order they were
 * played, each once.
 */
class DayBlock(val startMs: Long, val endMs: Long, val playedMs: Long, val record: ShelfRecord?, val songs: List<Song>)

/** Turns the play events of some days into the blocks of the Day home screen. Pure. */
object DayLog {
    /** Shorter than this was only skipped through. */
    const val MIN_HEARD_MS = 30_000L
    /** So many songs of an album in a row stand as the album; fewer belong to the mix around them. */
    const val MIN_ALBUM_RUN = 3

    private class Play(val event: PlayEventRecord, val song: Song, val record: ShelfRecord?)

    fun blocks(events: List<PlayEventRecord>, records: List<ShelfRecord>, zone: TimeZone): Map<LocalDate, List<DayBlock>> {
        if (events.isEmpty()) return emptyMap()
        val songs = HashMap<Long, Pair<Song, ShelfRecord>>()
        for (r in records) for (s in r.album.songs) songs[s.id] = s to r
        return events.sortedBy { it.startedAtMs }.filter { it.playedMs >= MIN_HEARD_MS }
            .mapNotNull { e -> songs[e.songId]?.let { (s, r) -> Play(e, s, r.takeIf(ShelfRecord::isKnown)) } }
            .groupBy { ListeningDiary.dayOf(it.event.startedAtMs, zone) }
            .mapValues { (_, day) -> sittings(day).flatMap(::split) }
    }

    /** Cut where nothing was played for a while. */
    private fun sittings(day: List<Play>): List<List<Play>> = day.runs { a, b -> b.event.startedAtMs - a.event.endedAtMs <= AlbumPlaythroughs.SESSION_GAP_MS }

    private fun split(sitting: List<Play>): List<DayBlock> {
        val runs = sitting.runs { a, b -> a.record === b.record }
        // Short runs next to each other are one mix; a sitting with a single record is that record even if it is short.
        return runs.runs { a, b -> !standsAlone(a) && !standsAlone(b) }.map { part ->
            val plays = part.flatten()
            val record = plays.first().record.takeIf { r -> r != null && plays.all { it.record === r } }
            DayBlock(
                plays.first().event.startedAtMs, plays.last().event.endedAtMs, plays.sumOf { it.event.playedMs }, record, plays.map { it.song }.distinctBy { it.id },
            )
        }
    }

    private fun standsAlone(run: List<Play>) = run.first().record != null && run.distinctBy { it.song.id }.size >= MIN_ALBUM_RUN

    private inline fun <T> List<T>.runs(together: (T, T) -> Boolean): List<List<T>> {
        val out = ArrayList<MutableList<T>>()
        for (item in this) {
            val last = out.lastOrNull()
            if (last != null && together(last.last(), item)) last += item else out += mutableListOf(item)
        }
        return out
    }
}

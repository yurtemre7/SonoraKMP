package de.yurtemre.sonora.shared.home

import de.yurtemre.sonora.shared.library.ArtistParser
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.PlayEventRecord
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import de.yurtemre.sonora.shared.stats.ListeningDiary
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus

/** True statements about the library and its history for the Page home screen. Pure. */
object PageFacts {
    /** An album with one song never played, all others played. */
    data class OneLeft(val record: ShelfRecord, val song: Song)

    /** Listening time of the last seven days, oldest first; the last one is today. */
    data class Week(val days: List<LocalDate>, val perDayMs: List<Long>) {
        val totalMs: Long get() = perDayMs.sum()
        /** The first of the longest days. */
        val busiest: LocalDate get() = days[perDayMs.indexOf(perDayMs.max())]
    }

    private const val MIN_ONE_LEFT_TRACKS = 6
    /** Interludes and skits are not worth a sentence. */
    private const val MIN_SONG_MS = 60_000L
    private const val MIN_WEEK_MS = 5 * 60_000L
    private const val MIN_YEAR_AGO_PLAYS = 3
    private const val LONG_SILENCE_MS = 60L * 24 * 60 * 60 * 1000

    /** The record of the day: any album, more often one that was not heard yet or not for a while. */
    fun recordOfTheDay(records: List<ShelfRecord>, nowMs: Long, day: Long): ShelfRecord? {
        val known = records.filter { it.isKnown }
        val candidates = known.filter { it.album.songs.size >= 3 }.ifEmpty { known }.ifEmpty { records }
        return DayPick.of(candidates, day, { it.key }) {
            val last = it.lastPlayedAtMs
            when {
                last == null && it.plays == 0 -> 3
                last == null || nowMs - last > LONG_SILENCE_MS -> 2
                else -> 1
            }
        }
    }

    fun oneLeft(records: List<ShelfRecord>, stats: StatsSnapshot, day: Long): OneLeft? {
        fun untouched(s: Song) = stats.songs[s.id].let { it == null || it.plays == 0 && it.lastPlayedAtMs == null }
        fun name(s: Song) = s.titleLower to ArtistParser.parse(s.artist).first().lowercase()
        val found = records.filter { it.isKnown && it.album.songs.size >= MIN_ONE_LEFT_TRACKS && it.plays >= it.album.songs.size - 1 }.mapNotNull { r ->
            val song = r.album.songs.filter(::untouched).singleOrNull() ?: return@mapNotNull null
            if (song.durationMs < MIN_SONG_MS || r.album.songs.any { it.id != song.id && (stats.songs[it.id]?.plays ?: 0) == 0 }) null else OneLeft(r, song)
        }
        if (found.isEmpty()) return null
        // The same song on another record may have been played.
        val played = records.asSequence().flatMap { it.album.songs }.filterNot(::untouched).mapTo(HashSet(), ::name)
        return DayPick.of(found.filter { name(it.song) !in played }, day, { it.record.key })
    }

    /** Null when next to nothing was played. [events] cover at least the seven days up to [today]. */
    fun week(events: List<PlayEventRecord>, today: LocalDate, zone: TimeZone): Week? {
        val days = (6 downTo 0).map { today.minus(DatePeriod(days = it)) }
        val perDay = HashMap<LocalDate, Long>()
        val from = ListeningDiary.dayBoundsMs(days.first(), zone).first
        for (e in events) if (e.startedAtMs >= from) perDay.merge(ListeningDiary.dayOf(e.startedAtMs, zone), e.playedMs.coerceAtLeast(0), Long::plus)
        return Week(days, days.map { perDay[it] ?: 0L }).takeIf { it.totalMs >= MIN_WEEK_MS }
    }

    /** The album heard longest on that day, if music was played on it at all. [events] are that day's. */
    fun mostHeard(events: List<PlayEventRecord>, records: List<ShelfRecord>): ShelfRecord? {
        if (events.isEmpty()) return null
        val songs = HashMap<Long, Pair<ShelfRecord, Song>>()
        for (r in records) for (s in r.album.songs) songs[s.id] = r to s
        val plays = ListeningDiary.plays(events) { songs[it]?.second?.durationMs }.filter { it.songId in songs }
        if (plays.size < MIN_YEAR_AGO_PLAYS) return null
        val time = LinkedHashMap<ShelfRecord, Long>()
        for (e in plays) songs[e.songId]?.first?.takeIf { it.isKnown }?.let { time.merge(it, e.playedMs, Long::plus) }
        return time.maxByOrNull { it.value }?.key
    }
}

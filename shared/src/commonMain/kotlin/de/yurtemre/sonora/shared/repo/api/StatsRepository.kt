package de.yurtemre.sonora.shared.repo.api

import de.yurtemre.sonora.shared.stats.PlayEndReason
import de.yurtemre.sonora.shared.stats.PlayTrace
import kotlinx.coroutines.flow.Flow

/** Listening stats in Room (STAT-01..07); every event is one transaction (STAT-07, D-29). */
interface StatsRepository {
    /**
     * Live statistics for screens: one read of the tables per change, shared by all collectors. Its first value can be
     * one change behind; use [currentSnapshot] to read once.
     */
    val snapshot: Flow<StatsSnapshot>
    /** The statistics as stored right now. For everything that keeps, sends or decides on them. */
    suspend fun currentSnapshot(): StatsSnapshot

    /** STAT-01 recent milestone. */
    suspend fun recordRecent(songId: Long, atMs: Long)
    /** STAT-01 complete milestone (plays, weekday Sun=0, first-played, playlist). [hour] is the local hour 0..23 (-1 = unknown, no slot counted). */
    suspend fun recordCompleteListen(songId: Long, atMs: Long, weekday: Int, localDate: String, playlistId: String?, hour: Int = -1)
    /** STAT-02 */
    suspend fun recordSkip(songId: Long)
    suspend fun recordRestart(songId: Long)
    suspend fun recordShuffleSession()
    /**
     * Roadmap rank 35: one `play_events` row per play. A play already written with this [startedAtMs] is
     * brought up to date, so it can be stored while it goes on and again at its end. Honours [pauseRecording].
     */
    suspend fun recordPlayEvent(songId: Long, startedAtMs: Long, endedAtMs: Long, playedMs: Long, endPositionMs: Long, reason: PlayEndReason)
    /** Deletes events that started before [cutoffMs], in bounded batches; returns the rows removed. */
    suspend fun prunePlayEvents(cutoffMs: Long): Int

    /** Listening diary: start instants of the newest [limit] events, newest first. Re-emits when events change. */
    fun observePlayEventStarts(limit: Int = DIARY_START_LIMIT): Flow<List<Long>>
    /** Events with `fromMs <= startedAtMs < toMs`, oldest first, at most [limit]. */
    suspend fun playEventsBetween(fromMs: Long, toMs: Long, limit: Int = DIARY_DAY_LIMIT): List<PlayEventRecord>
    /** Every event as a [PlayTrace], oldest first; re-emits when events change. Feeds "albums heard start to finish". */
    fun observePlayTraces(): Flow<List<PlayTrace>>
    /** Times the album made of [songIds] was heard start to finish, without reading the plays of other songs. */
    fun observeAlbumPlaythroughs(songIds: List<Long>): Flow<Int>
    /** Start instant of the oldest event, or null when there are none. */
    suspend fun earliestPlayEventMs(): Long?
    /** Export paging: events with `id > afterId` in id order, at most [limit]. */
    suspend fun playEventsAfter(afterId: Long, limit: Int): List<PlayEventRecord>
    /** "Forget this day": deletes events with `fromMs <= startedAtMs < toMs` in bounded batches; returns the rows removed. */
    suspend fun deletePlayEventsBetween(fromMs: Long, toMs: Long): Int

    /** STAT-02: nesting counter; while paused, record calls are no-ops (restore). */
    fun pauseRecording()
    fun resumeRecording()

    /** STAT-06 */
    suspend fun reset()
    /** BAK-04: replace all stats with the remapped backup snapshot. */
    suspend fun replaceAll(snapshot: StatsSnapshot)
    /**
     * DSYNC-06: adds a device sync stats difference ([de.yurtemre.sonora.shared.devicesync.StatsDelta.merge]
     * semantics) in one transaction. Like [replaceAll] it is an import and runs even while recording is paused.
     */
    suspend fun mergeDelta(delta: StatsSnapshot)
    /** D-49: move per-song stats from old to new ids (collisions summed, lastPlayed max). */
    suspend fun relinkSongIds(idRemap: Map<Long, Long>)
}

const val DIARY_START_LIMIT = 500_000
const val DIARY_DAY_LIMIT = 1_000

/** One row of `play_events` as the diary sees it. [reason] is [PlayEndReason.code]. */
data class PlayEventRecord(
    val id: Long, val songId: Long, val startedAtMs: Long, val endedAtMs: Long,
    val playedMs: Long, val endPositionMs: Long, val reason: Int,
)

/** Raw stats state (audit/data §11). */
data class StatsSnapshot(
    val songs: Map<Long, SongStats> = emptyMap(),
    /** Weekday Sun=0..Sat=6 → count. */
    val weekdayCounts: Map<Int, Int> = emptyMap(),
    val playlistPlays: Map<String, Int> = emptyMap(),
    val completeListens: Int = 0,
    val shuffleSessions: Int = 0,
    val firstPlayedSongId: Long? = null,
    /** yyyy-MM-dd local. */
    val firstPlayedDate: String? = null,
)

data class SongStats(
    val plays: Int = 0,
    val skips: Int = 0,
    val restarts: Int = 0,
    val lastPlayedAtMs: Long? = null,
    /** Plays recorded since slot tracking began. In backups (optional `song_slot_plays`) but not in device sync. */
    val slotPlays: SlotPlays = SlotPlays(),
)

/** Complete listens per time-of-day slot; index order matches `TimeOfDayMix.Slot.ordinal`. */
data class SlotPlays(
    val morning: Int = 0,
    val afternoon: Int = 0,
    val evening: Int = 0,
    val night: Int = 0,
) {
    val total: Int get() = morning + afternoon + evening + night
    operator fun plus(o: SlotPlays) = SlotPlays(morning + o.morning, afternoon + o.afternoon, evening + o.evening, night + o.night)
    fun of(slotOrdinal: Int): Int = when (slotOrdinal) { 0 -> morning; 1 -> afternoon; 2 -> evening; 3 -> night; else -> 0 }
    fun increment(slotOrdinal: Int): SlotPlays = when (slotOrdinal) {
        0 -> copy(morning = morning + 1)
        1 -> copy(afternoon = afternoon + 1)
        2 -> copy(evening = evening + 1)
        3 -> copy(night = night + 1)
        else -> this
    }
}

package de.yurtemre.sonora.shared.repo.impl

import androidx.room.deferredTransaction
import androidx.room.immediateTransaction
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import de.yurtemre.sonora.shared.db.PlayEventEntity
import de.yurtemre.sonora.shared.db.PlaylistStatsEntity
import de.yurtemre.sonora.shared.db.SongStatsEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.db.StatsDao
import de.yurtemre.sonora.shared.db.StatsSummaryEntity
import de.yurtemre.sonora.shared.db.WeekdayStatsEntity
import de.yurtemre.sonora.shared.devicesync.StatsDelta
import de.yurtemre.sonora.shared.library.TimeOfDayMix
import de.yurtemre.sonora.shared.repo.api.PlayEventRecord
import de.yurtemre.sonora.shared.repo.api.SlotPlays
import de.yurtemre.sonora.shared.repo.api.SongStats
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import de.yurtemre.sonora.shared.stats.AlbumPlay
import de.yurtemre.sonora.shared.stats.AlbumPlaythroughs
import de.yurtemre.sonora.shared.stats.PlayEndReason
import de.yurtemre.sonora.shared.stats.PlayTrace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * STAT-01..07: each event is one immediate transaction (D-29).
 * `stats_summary.first_played_date` is a Long column; the `yyyy-MM-dd` date is stored as `yyyyMMdd`.
 */
@OptIn(ExperimentalAtomicApi::class)
class StatsRepositoryImpl(
    private val db: SonoraDatabase,
    /** Keeps the shared [snapshot]; null = every collector reads the tables for itself. */
    scope: CoroutineScope? = null,
    /** How long the shared [snapshot] goes on after its last collector left (rotation, screen changes). */
    snapshotStopMs: Long = 5_000,
    /** Runs after [reset]: device sync then counts this phone's plays from zero as well. */
    private val onReset: suspend () -> Unit = {},
) : StatsRepository {
    private val dao = db.statsDao()
    private val songs = db.songDao()
    private val playEvents = db.playEventDao()
    private val pauseDepth = AtomicInt(0)

    /** A play writes up to four tables in one transaction: watched together, that is one new snapshot and not four. */
    private val live: Flow<StatsSnapshot> =
        db.invalidationTracker.createFlow("song_stats", "weekday_stats", "playlist_stats", "stats_summary")
            .map { currentSnapshot() }.distinctUntilChanged().flowOn(Dispatchers.Default)

    // An old value is not kept once nobody collects: the next collector waits for a fresh one.
    override val snapshot: Flow<StatsSnapshot> =
        if (scope == null) live
        else live.shareIn(scope, SharingStarted.WhileSubscribed(snapshotStopMs, replayExpirationMillis = 0), replay = 1)

    override suspend fun currentSnapshot(): StatsSnapshot = db.useReaderConnection { c -> c.deferredTransaction { readSnapshot() } }

    /** Call inside a transaction, so that the four tables belong together. */
    private suspend fun readSnapshot(): StatsSnapshot {
        val sum = dao.getSummary()
        return StatsSnapshot(
            songs = dao.getAllSongStats().associate { it.songId to it.toSongStats() },
            weekdayCounts = dao.getAllWeekdayStats().associate { it.day to it.plays },
            playlistPlays = dao.getAllPlaylistStats().associate { it.playlistId to it.plays },
            completeListens = sum?.completeSongListens ?: 0,
            shuffleSessions = sum?.shuffleSessionStarts ?: 0,
            firstPlayedSongId = sum?.firstPlayedSongId?.takeIf { it >= 0 },
            firstPlayedDate = sum?.firstPlayedDate?.let(::decodeDate),
        )
    }

    private val paused get() = pauseDepth.load() > 0

    private suspend inline fun tx(crossinline block: suspend () -> Unit) {
        if (paused) return
        db.useWriterConnection { c -> c.immediateTransaction { block() } }
    }

    private suspend fun song(id: Long): SongStatsEntity =
        dao.getSongStats(id) ?: SongStatsEntity(id, songs.getById(id)?.filePath)

    override suspend fun recordRecent(songId: Long, atMs: Long) = tx {
        dao.upsertSongStats(listOf(song(songId).copy(lastPlayedAtMs = atMs)))
    }

    override suspend fun recordCompleteListen(songId: Long, atMs: Long, weekday: Int, localDate: String, playlistId: String?, hour: Int) = tx {
        val s = song(songId)
        dao.upsertSongStats(listOf(
            (if (hour in 0..23) s.withSlotPlays(s.slotPlays().increment(TimeOfDayMix.slotFor(hour).ordinal)) else s)
                .copy(plays = s.plays + 1)
        ))
        val w = dao.getWeekday(weekday) ?: WeekdayStatsEntity(weekday)
        dao.upsertWeekdayStats(listOf(w.copy(plays = w.plays + 1)))
        if (playlistId != null) {
            val p = dao.getPlaylistStats(playlistId) ?: PlaylistStatsEntity(playlistId)
            dao.upsertPlaylistStats(listOf(p.copy(plays = p.plays + 1)))
        }
        val sum = dao.getSummary() ?: StatsSummaryEntity()
        dao.upsertSummary(
            if (sum.firstPlayedSongId < 0) sum.copy(completeSongListens = sum.completeSongListens + 1,
                firstPlayedSongId = songId, firstPlayedDate = encodeDate(localDate))
            else sum.copy(completeSongListens = sum.completeSongListens + 1)
        )
    }

    override suspend fun recordSkip(songId: Long) = tx { song(songId).let { dao.upsertSongStats(listOf(it.copy(skips = it.skips + 1))) } }
    override suspend fun recordRestart(songId: Long) = tx { song(songId).let { dao.upsertSongStats(listOf(it.copy(restarts = it.restarts + 1))) } }
    override suspend fun recordShuffleSession() = tx {
        val sum = dao.getSummary() ?: StatsSummaryEntity()
        dao.upsertSummary(sum.copy(shuffleSessionStarts = sum.shuffleSessionStarts + 1))
    }

    override suspend fun recordPlayEvent(
        songId: Long, startedAtMs: Long, endedAtMs: Long, playedMs: Long, endPositionMs: Long, reason: PlayEndReason,
    ) = tx {
        if (playEvents.update(startedAtMs, endedAtMs, playedMs, endPositionMs, reason.code) > 0) return@tx
        playEvents.insert(PlayEventEntity(
            songId = songId, startedAtMs = startedAtMs, endedAtMs = endedAtMs,
            playedMs = playedMs, endPositionMs = endPositionMs, reason = reason.code,
        ))
    }

    override suspend fun prunePlayEvents(cutoffMs: Long): Int {
        var total = 0
        repeat(PRUNE_MAX_BATCHES) {
            val n = playEvents.deleteOlderThan(cutoffMs, PRUNE_BATCH)
            total += n
            if (n < PRUNE_BATCH) return total
        }
        return total
    }

    override fun observePlayEventStarts(limit: Int): Flow<List<Long>> = playEvents.observeStartTimes(limit)

    override suspend fun playEventsBetween(fromMs: Long, toMs: Long, limit: Int): List<PlayEventRecord> =
        playEvents.between(fromMs, toMs, limit).map { it.toRecord() }

    override fun observePlayTraces(): Flow<List<PlayTrace>> =
        playEvents.observeTraces().map { rows -> rows.map { PlayTrace(it.songId, it.startedAtMs, it.endedAtMs, it.reason) } }

    override fun observeAlbumPlaythroughs(songIds: List<Long>): Flow<Int> {
        val ids = songIds.toSet()
        if (ids.size < 2) return flowOf(0) // a single never counts
        return db.invalidationTracker.createFlow("play_events").map {
            val plays = ids.chunked(ID_CHUNK).flatMap { playEvents.albumPlays(it) }
            AlbumPlaythroughs.countAlbum(
                plays.map { AlbumPlay(it.id, PlayTrace(it.songId, it.startedAtMs, it.endedAtMs, it.reason), it.previousSongId) }, ids,
            )
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    override suspend fun earliestPlayEventMs(): Long? = playEvents.earliestStartMs()

    override suspend fun playEventsAfter(afterId: Long, limit: Int): List<PlayEventRecord> =
        playEvents.pageAfter(afterId, limit).map { it.toRecord() }

    override suspend fun deletePlayEventsBetween(fromMs: Long, toMs: Long): Int {
        var total = 0
        repeat(PRUNE_MAX_BATCHES) {
            val n = playEvents.deleteBetween(fromMs, toMs, PRUNE_BATCH)
            total += n
            if (n < PRUNE_BATCH) return total
        }
        return total
    }

    private fun PlayEventEntity.toRecord() = PlayEventRecord(id, songId, startedAtMs, endedAtMs, playedMs, endPositionMs, reason)

    override fun pauseRecording() { pauseDepth.fetchAndAdd(1) }
    override fun resumeRecording() {
        while (true) {
            val v = pauseDepth.load()
            if (v == 0 || pauseDepth.compareAndSet(v, v - 1)) return
        }
    }

    override suspend fun reset() { dao.clearAll(); playEvents.clearAll(); onReset() }

    override suspend fun replaceAll(snapshot: StatsSnapshot) {
        db.useWriterConnection { c ->
            c.immediateTransaction {
                dao.clearAll()
                dao.upsertSongStats(snapshot.songs.map { (id, s) ->
                    SongStatsEntity(id, songs.getById(id)?.filePath, s.plays, s.skips, s.restarts, s.lastPlayedAtMs).withSlotPlays(s.slotPlays)
                })
                dao.upsertWeekdayStats(snapshot.weekdayCounts.map { WeekdayStatsEntity(it.key, it.value) })
                dao.upsertPlaylistStats(snapshot.playlistPlays.map { PlaylistStatsEntity(it.key, it.value) })
                dao.upsertSummary(StatsSummaryEntity(
                    completeSongListens = snapshot.completeListens,
                    firstPlayedSongId = snapshot.firstPlayedSongId ?: -1,
                    firstPlayedDate = snapshot.firstPlayedDate?.let(::encodeDate),
                    shuffleSessionStarts = snapshot.shuffleSessions,
                ))
            }
        }
    }

    override suspend fun mergeDelta(delta: StatsSnapshot) {
        db.useWriterConnection { c ->
            c.immediateTransaction {
                val rows = dao.getAllSongStats().associateBy { it.songId }
                val sum = dao.getSummary()
                val current = StatsSnapshot(
                    songs = rows.mapValues { (_, r) -> r.toSongStats() },
                    weekdayCounts = dao.getAllWeekdayStats().associate { it.day to it.plays },
                    playlistPlays = dao.getAllPlaylistStats().associate { it.playlistId to it.plays },
                    completeListens = sum?.completeSongListens ?: 0,
                    shuffleSessions = sum?.shuffleSessionStarts ?: 0,
                    firstPlayedSongId = sum?.firstPlayedSongId?.takeIf { it >= 0 },
                    firstPlayedDate = sum?.firstPlayedDate?.let(::decodeDate),
                )
                val merged = StatsDelta.merge(current, delta)
                // Only rows the delta touches change; existing rows keep their stored path.
                dao.upsertSongStats(delta.songs.keys.map { id ->
                    val s = merged.songs.getValue(id)
                    SongStatsEntity(id, rows[id]?.filePath ?: songs.getById(id)?.filePath, s.plays, s.skips, s.restarts, s.lastPlayedAtMs)
                        .withSlotPlays(s.slotPlays)
                })
                dao.upsertWeekdayStats(delta.weekdayCounts.keys.map { WeekdayStatsEntity(it, merged.weekdayCounts.getValue(it)) })
                dao.upsertPlaylistStats(delta.playlistPlays.keys.map { PlaylistStatsEntity(it, merged.playlistPlays.getValue(it)) })
                dao.upsertSummary((sum ?: StatsSummaryEntity()).copy(
                    completeSongListens = merged.completeListens,
                    firstPlayedSongId = merged.firstPlayedSongId ?: -1,
                    firstPlayedDate = merged.firstPlayedDate?.let(::encodeDate),
                    shuffleSessionStarts = merged.shuffleSessions,
                ))
            }
        }
    }

    override suspend fun relinkSongIds(idRemap: Map<Long, Long>) {
        if (idRemap.isEmpty()) return
        db.useWriterConnection { c -> c.immediateTransaction {
            dao.moveSongStats(idRemap)
            idRemap.forEach { (old, new) -> if (old != new) playEvents.remapSong(old, new) }
        } }
    }

    private companion object {
        const val PRUNE_BATCH = 1_000
        const val PRUNE_MAX_BATCHES = 50
        /** SQLite takes at most 999 bound values. */
        const val ID_CHUNK = 900
    }

    private fun encodeDate(d: String): Long? = d.replace("-", "").toLongOrNull()
    private fun decodeDate(v: Long): String {
        val s = v.toString().padStart(8, '0')
        return "${s.substring(0, 4)}-${s.substring(4, 6)}-${s.substring(6, 8)}"
    }
}

/**
 * Moves per-song stats from old to new ids (collisions summed, lastPlayed max) and the first-played song.
 * Call inside a write transaction (D-49 relink, D-72 replace).
 */
internal suspend fun StatsDao.moveSongStats(idRemap: Map<Long, Long>) {
    val all = getAllSongStats().associateBy { it.songId }.toMutableMap()
    val moved = idRemap.filter { (old, new) -> old != new && old in all }
    for ((old, new) in moved) {
        val src = all.remove(old)!!
        val dst = all[new]
        all[new] = if (dst == null) src.copy(songId = new) else dst.copy(
            plays = dst.plays + src.plays, skips = dst.skips + src.skips, restarts = dst.restarts + src.restarts,
            lastPlayedAtMs = listOfNotNull(dst.lastPlayedAtMs, src.lastPlayedAtMs).maxOrNull(),
            filePath = dst.filePath ?: src.filePath,
            playsMorning = dst.playsMorning + src.playsMorning, playsAfternoon = dst.playsAfternoon + src.playsAfternoon,
            playsEvening = dst.playsEvening + src.playsEvening, playsNight = dst.playsNight + src.playsNight,
        )
    }
    if (moved.isEmpty()) return
    deleteSongStats(moved.keys.toList())
    upsertSongStats(moved.values.toSet().mapNotNull { all[it] })
    val sum = getSummary()
    val first = sum?.firstPlayedSongId
    if (sum != null && first != null && first in moved) upsertSummary(sum.copy(firstPlayedSongId = moved.getValue(first)))
}

private fun SongStatsEntity.slotPlays() = SlotPlays(playsMorning, playsAfternoon, playsEvening, playsNight)
private fun SongStatsEntity.withSlotPlays(p: SlotPlays) =
    copy(playsMorning = p.morning, playsAfternoon = p.afternoon, playsEvening = p.evening, playsNight = p.night)
private fun SongStatsEntity.toSongStats() = SongStats(plays, skips, restarts, lastPlayedAtMs, slotPlays())

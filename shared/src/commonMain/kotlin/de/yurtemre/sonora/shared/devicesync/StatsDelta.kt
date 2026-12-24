package de.yurtemre.sonora.shared.devicesync

import de.yurtemre.sonora.shared.repo.api.SongStats
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot

/** Adds a stats difference (what [PlayLedger] found to be new, DSYNC-06/18) to the statistics of this phone. */
object StatsDelta {
    /** Maps the paths of [delta] to song ids; unknown paths are dropped. */
    fun toSnapshotDelta(delta: SyncStats, pathToReceiverId: Map<String, Long>): StatsSnapshot {
        val songs = HashMap<Long, SongStats>()
        for ((path, c) in delta.songs) {
            val id = pathToReceiverId[path] ?: continue
            val add = SongStats(c.plays, c.skips, c.restarts, c.lastPlayedAtMs)
            songs[id] = songs[id]?.let { sumSong(it, add) } ?: add
        }
        for ((path, ms) in delta.recentlyPlayed) {
            val id = pathToReceiverId[path] ?: continue
            val cur = songs[id] ?: SongStats()
            songs[id] = cur.copy(lastPlayedAtMs = maxNullable(cur.lastPlayedAtMs, ms))
        }
        val firstId = delta.firstPlayedPath?.let { pathToReceiverId[it] }
        return StatsSnapshot(
            songs = songs,
            weekdayCounts = delta.weekday,
            playlistPlays = delta.playlistPlays,
            completeListens = delta.completeListens,
            shuffleSessions = delta.shuffleSessions,
            firstPlayedSongId = firstId,
            firstPlayedDate = if (firstId != null) delta.firstPlayedDate else null,
        )
    }

    fun merge(receiver: StatsSnapshot, delta: StatsSnapshot): StatsSnapshot {
        val songs = HashMap(receiver.songs)
        for ((id, d) in delta.songs) {
            songs[id] = songs[id]?.let { sumSong(it, d) } ?: d
        }
        val useDelta = delta.firstPlayedSongId != null && delta.firstPlayedDate != null &&
            (receiver.firstPlayedDate == null || delta.firstPlayedDate < receiver.firstPlayedDate)
        return StatsSnapshot(
            songs = songs,
            weekdayCounts = sumCounts(receiver.weekdayCounts, delta.weekdayCounts),
            playlistPlays = sumCounts(receiver.playlistPlays, delta.playlistPlays),
            completeListens = receiver.completeListens + delta.completeListens,
            shuffleSessions = receiver.shuffleSessions + delta.shuffleSessions,
            firstPlayedSongId = if (useDelta) delta.firstPlayedSongId else receiver.firstPlayedSongId,
            firstPlayedDate = if (useDelta) delta.firstPlayedDate else receiver.firstPlayedDate,
        )
    }

    private fun <K> sumCounts(a: Map<K, Int>, b: Map<K, Int>): Map<K, Int> {
        val out = HashMap(a)
        for ((k, v) in b) out[k] = (out[k] ?: 0) + v
        return out
    }

    private fun sumSong(a: SongStats, b: SongStats) = SongStats(
        plays = a.plays + b.plays,
        skips = a.skips + b.skips,
        restarts = a.restarts + b.restarts,
        lastPlayedAtMs = maxNullable(a.lastPlayedAtMs, b.lastPlayedAtMs),
        slotPlays = a.slotPlays + b.slotPlays,
    )

    private fun maxNullable(a: Long?, b: Long?): Long? = when {
        a == null -> b
        b == null -> a
        else -> maxOf(a, b)
    }
}

/** Sender-side helper: expresses a local snapshot by absolute file path. Songs with unknown paths are skipped. */
fun SyncStats.Companion.fromSnapshot(snapshot: StatsSnapshot, pathOf: (Long) -> String?): SyncStats {
    val songs = LinkedHashMap<String, SongCounters>()
    val recent = LinkedHashMap<String, Long>()
    for ((id, s) in snapshot.songs) {
        val path = pathOf(id) ?: continue
        songs[path] = SongCounters(s.plays, s.skips, s.restarts, s.lastPlayedAtMs)
        s.lastPlayedAtMs?.let { recent[path] = it }
    }
    return SyncStats(
        songs = songs,
        weekday = snapshot.weekdayCounts,
        playlistPlays = snapshot.playlistPlays,
        completeListens = snapshot.completeListens,
        shuffleSessions = snapshot.shuffleSessions,
        firstPlayedPath = snapshot.firstPlayedSongId?.let(pathOf),
        firstPlayedDate = snapshot.firstPlayedDate,
        recentlyPlayed = recent,
    )
}

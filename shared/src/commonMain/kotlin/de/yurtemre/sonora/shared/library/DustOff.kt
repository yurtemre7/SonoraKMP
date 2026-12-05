package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot

/**
 * Home "Dust off" row: songs once loved (a favourite, or at least [MIN_PLAYS] plays) that have not been played for
 * [DORMANT_MS] (90 days) or more. A song with no recorded last play is left out: without a date there is no way to
 * say it was dropped, and it would otherwise flood the row for a fresh import. Ordered by plays (most loved first),
 * then longest silent first, then title and id, so the result is deterministic. At most [DEFAULT_LIMIT] songs; empty
 * means the section is hidden. Pure: [nowMs] comes from the caller's clock.
 */
object DustOff {
    const val MIN_PLAYS = 5
    const val DORMANT_MS = 90L * 24 * 60 * 60 * 1000
    const val DEFAULT_LIMIT = 12

    private class Candidate(val song: Song, val plays: Int, val lastPlayedAtMs: Long)

    private val order: Comparator<Candidate> = Comparator { a, b ->
        b.plays.compareTo(a.plays)
            .let { if (it != 0) it else a.lastPlayedAtMs.compareTo(b.lastPlayedAtMs) }
            .let { if (it != 0) it else a.song.titleLower.compareTo(b.song.titleLower) }
            .let { if (it != 0) it else a.song.id.compareTo(b.song.id) }
    }

    fun songs(
        songs: List<Song>,
        stats: StatsSnapshot,
        favoriteIds: Set<Long>,
        nowMs: Long,
        limit: Int = DEFAULT_LIMIT,
    ): List<Song> {
        if (limit <= 0) return emptyList()
        return songs.asSequence()
            .distinctBy { it.id }
            .mapNotNull { s ->
                val st = stats.songs[s.id] ?: return@mapNotNull null
                val last = st.lastPlayedAtMs ?: return@mapNotNull null
                val loved = s.id in favoriteIds || st.plays >= MIN_PLAYS
                if (loved && nowMs - last >= DORMANT_MS) Candidate(s, st.plays, last) else null
            }
            .sortedWith(order)
            .map { it.song }
            .take(limit)
            .toList()
    }
}

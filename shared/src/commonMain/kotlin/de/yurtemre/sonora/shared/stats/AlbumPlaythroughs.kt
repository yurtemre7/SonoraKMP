package de.yurtemre.sonora.shared.stats

/** One row of `play_events` reduced to what [AlbumPlaythroughs] needs. [reason] is [PlayEndReason.code]. */
data class PlayTrace(val songId: Long, val startedAtMs: Long, val endedAtMs: Long, val reason: Int)

/** A play of one album's song; [previousSongId] is what was played right before it, whatever album that is from. */
data class AlbumPlay(val id: Long, val trace: PlayTrace, val previousSongId: Long?)

/**
 * "Albums heard start to finish", derived from `play_events` on demand (no table of its own).
 *
 * A playthrough of an album is a run in which every one of its tracks ended [PlayEndReason.Completed], where
 * - the run is not interrupted by a play of any song outside that album (skips and restarts of the album's own
 *   tracks are fine), and
 * - no more than [SESSION_GAP_MS] lies between one play ending and the next of the album starting, so a pause for
 *   a phone call stays one session but the next day is a new one.
 * Albums with fewer than two tracks never count: a single is trivially complete.
 */
object AlbumPlaythroughs {
    const val SESSION_GAP_MS = 45 * 60_000L

    /**
     * Times each album was heard start to finish. [albumOf] maps song id to an album key; songs it does not know
     * (deleted, or outside the albums of interest) count as "another album" and interrupt runs. Albums never heard
     * through are left out of the result.
     */
    fun count(traces: List<PlayTrace>, albumOf: Map<Long, String>): Map<String, Int> {
        val sizes = albumOf.values.groupingBy { it }.eachCount()
        val runs = HashMap<String, Run>()
        val done = HashMap<String, Int>()
        for (t in traces.sortedWith(compareBy({ it.startedAtMs }, { it.endedAtMs }))) {
            val key = albumOf[t.songId]
            if (key == null) { runs.clear(); continue }
            // A play of this album ends the runs of every other album.
            runs.keys.retainAll(setOf(key))
            val size = sizes[key] ?: 0
            if (size < 2) continue
            var run = runs[key]
            if (run != null && t.startedAtMs - run.lastEndMs > SESSION_GAP_MS) run = null
            if (run == null) { run = Run(t.endedAtMs); runs[key] = run }
            run.lastEndMs = maxOf(run.lastEndMs, t.endedAtMs)
            if (t.reason == PlayEndReason.Completed.code) run.heard.add(t.songId)
            if (run.heard.size >= size) {
                done[key] = (done[key] ?: 0) + 1
                runs.remove(key)
            }
        }
        return done
    }

    /** [count] for the one album made of [songIds], from its own [plays] alone. */
    fun countAlbum(plays: List<AlbumPlay>, songIds: Set<Long>): Int {
        if (songIds.size < 2) return 0
        var done = 0
        var run: Run? = null
        for ((_, t, previous) in plays.sortedWith(compareBy({ it.trace.startedAtMs }, { it.trace.endedAtMs }, { it.id }))) {
            val interrupted = previous == null || previous !in songIds || (run != null && t.startedAtMs - run.lastEndMs > SESSION_GAP_MS)
            val r = if (run == null || interrupted) Run(t.endedAtMs) else run
            r.lastEndMs = maxOf(r.lastEndMs, t.endedAtMs)
            if (t.reason == PlayEndReason.Completed.code) r.heard.add(t.songId)
            if (r.heard.size >= songIds.size) { done++; run = null } else run = r
        }
        return done
    }

    /** Distinct albums heard start to finish at least once. */
    fun albumsHeard(counts: Map<String, Int>): Int = counts.count { it.value > 0 }

    private class Run(var lastEndMs: Long) { val heard = HashSet<Long>() }
}

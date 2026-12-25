package de.yurtemre.sonora.shared.home

import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.repo.api.PlayEventRecord
import de.yurtemre.sonora.shared.stats.AlbumPlaythroughs
import de.yurtemre.sonora.shared.stats.ListenSessionTracker
import de.yurtemre.sonora.shared.stats.PlayEndReason

/** Where an album was left: the track to go on with (index in album order) and the position in it. */
data class Bookmark(val trackIndex: Int, val positionMs: Long, val leftAtMs: Long)

/**
 * Finds the albums that were left in the middle, from the play events. An album counts as being listened to when at
 * least [MIN_HEARD] of its tracks were heard one after the other in album order (a track may be repeated or skipped)
 * without another album in between or a long break; shuffled songs never look like that. An album that was heard to its
 * end has no bookmark.
 */
object Bookmarks {
    const val WINDOW_MS = 45L * 24 * 60 * 60 * 1000
    const val MIN_TRACKS = 4
    const val MIN_HEARD = 2

    private class Run(var last: PlayEventRecord, var index: Int, var heard: Int)

    /** [events] of the last [WINDOW_MS], any order. Keys are [AlbumGroup.key]. */
    fun find(events: List<PlayEventRecord>, albums: List<AlbumGroup>): Map<String, Bookmark> {
        val place = HashMap<Long, Pair<AlbumGroup, Int>>()
        for (a in albums) if (a.songs.size >= MIN_TRACKS) a.songs.forEachIndexed { i, s -> place[s.id] = a to i }
        val out = HashMap<String, Bookmark>()
        var album: AlbumGroup? = null
        var run: Run? = null

        fun close() {
            val a = album ?: return
            val r = run ?: return
            if (r.heard < MIN_HEARD) return
            val finished = heard(r.last, a.songs[r.index].durationMs)
            val next = if (finished) r.index + 1 else r.index
            if (next > a.songs.lastIndex) out.remove(a.key())
            else out[a.key()] = Bookmark(next, if (finished) 0 else r.last.endPositionMs, r.last.endedAtMs)
        }

        for (e in events.sortedBy { it.startedAtMs }) {
            val at = place[e.songId]
            val r = run
            if (at == null) { close(); album = null; run = null; continue }
            val (a, i) = at
            val counts = if (heard(e, a.songs[i].durationMs)) 1 else 0
            val goesOn = r != null && album === a && i - r.index in 0..2 && e.startedAtMs - r.last.endedAtMs <= AlbumPlaythroughs.SESSION_GAP_MS
            if (goesOn) {
                r!!.last = e
                r.index = i
                r.heard += counts
            } else {
                close()
                album = a
                // Going on with the album where it was left, another day, is still the same listen.
                val before = out[a.key()]
                run = Run(e, i, counts + if (before != null && i - before.trackIndex in 0..1) MIN_HEARD else 0)
            }
        }
        close()
        return out
    }

    private fun heard(e: PlayEventRecord, durationMs: Long): Boolean = e.reason == PlayEndReason.Completed.code ||
        durationMs > 0 && e.playedMs + ListenSessionTracker.TOLERANCE_MS >= ListenSessionTracker.completeMilestone(durationMs)
}

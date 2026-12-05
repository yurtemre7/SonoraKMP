package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.SongStats
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DustOffTest {
    private val now = 1_000_000_000_000L
    private val day = 24L * 60 * 60 * 1000

    private fun st(plays: Int, daysAgo: Long?) = SongStats(plays = plays, lastPlayedAtMs = daysAgo?.let { now - it * day })

    private fun run(
        songs: List<Song>,
        stats: List<Pair<Long, SongStats>> = emptyList(),
        favs: Set<Long> = emptySet(),
        limit: Int = DustOff.DEFAULT_LIMIT,
    ): List<Long> = DustOff.songs(songs, StatsSnapshot(songs = stats.toMap()), favs, now, limit).map { it.id }

    @Test fun highPlaysAndDormantQualifies() {
        assertEquals(listOf(1L), run(listOf(song(1)), listOf(1L to st(5, 100))))
    }

    @Test fun favouriteWithFewPlaysQualifies() {
        assertEquals(listOf(1L), run(listOf(song(1)), listOf(1L to st(1, 200)), favs = setOf(1L)))
    }

    @Test fun lowPlaysNotFavouriteIsLeftOut() {
        assertTrue(run(listOf(song(1)), listOf(1L to st(4, 400))).isEmpty())
    }

    @Test fun ninetyDayBoundaryIsInclusive() {
        val songs = listOf(song(1), song(2))
        assertEquals(listOf(1L), run(songs, listOf(1L to st(9, 90), 2L to st(9, 89))))
    }

    @Test fun neverPlayedAndMissingStatsAreLeftOut() {
        val songs = listOf(song(1), song(2))
        assertTrue(run(songs, listOf(2L to st(9, null)), favs = setOf(1L, 2L)).isEmpty())
    }

    @Test fun emptyLibraryOrNothingDormantIsEmpty() {
        assertTrue(run(emptyList()).isEmpty())
        assertTrue(run(listOf(song(1)), listOf(1L to st(50, 3))).isEmpty())
    }

    @Test fun ordersByPlaysThenLongestSilentThenTitleThenId() {
        val songs = listOf(song(1, "b"), song(2, "a"), song(3, "c"), song(4, "c"), song(5, "z"))
        val r = run(
            songs,
            listOf(1L to st(8, 100), 2L to st(8, 100), 3L to st(20, 95), 4L to st(20, 95), 5L to st(8, 300)),
        )
        // 20 plays first (title tie then id), then 8 plays: longest silent first (5), then title a before b.
        assertEquals(listOf(3L, 4L, 5L, 2L, 1L), r)
    }

    @Test fun capsAndIsStable() {
        val songs = (1L..30L).map { song(it) }
        val stats = songs.map { it.id to st(6, 120) }
        val first = run(songs, stats)
        assertEquals(DustOff.DEFAULT_LIMIT, first.size)
        assertEquals(first, run(songs.reversed(), stats))
        assertEquals(3, run(songs, stats, limit = 3).size)
        assertTrue(run(songs, stats, limit = 0).isEmpty())
    }

    @Test fun duplicateIdsCountOnce() {
        assertEquals(listOf(1L), run(listOf(song(1), song(1)), listOf(1L to st(6, 120))))
    }
}

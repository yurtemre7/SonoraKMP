package de.yurtemre.sonora.shared.stats

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AlbumPlaythroughsTest {
    private val min = 60_000L
    private val done = PlayEndReason.Completed.code
    private val skipped = PlayEndReason.Skipped.code

    /** Songs 1..3 are album "X", 4..5 album "Y", 6 is a single "S". */
    private val albums = mapOf(1L to "X", 2L to "X", 3L to "X", 4L to "Y", 5L to "Y", 6L to "S")

    /** A play of [song] starting at minute [at] and lasting 3 minutes. */
    private fun play(song: Long, at: Long, reason: Int = done) = PlayTrace(song, at * min, (at + 3) * min, reason)

    @Test fun nothingPlayedCountsNothing() = assertTrue(AlbumPlaythroughs.count(emptyList(), albums).isEmpty())

    @Test fun allTracksCompletedInARowCountOnce() {
        val r = AlbumPlaythroughs.count(listOf(play(1, 0), play(2, 3), play(3, 6)), albums)
        assertEquals(mapOf("X" to 1), r)
        assertEquals(1, AlbumPlaythroughs.albumsHeard(r))
    }

    @Test fun aMissingTrackMeansNotFinished() {
        assertTrue(AlbumPlaythroughs.count(listOf(play(1, 0), play(2, 3)), albums).isEmpty())
    }

    @Test fun aSkippedTrackDoesNotCountUntilItIsCompleted() {
        val r = AlbumPlaythroughs.count(listOf(play(1, 0), play(2, 3, skipped), play(3, 6)), albums)
        assertTrue(r.isEmpty())
        val fixed = AlbumPlaythroughs.count(listOf(play(1, 0), play(2, 3, skipped), play(2, 6), play(3, 9)), albums)
        assertEquals(mapOf("X" to 1), fixed)
    }

    @Test fun trackOrderDoesNotMatter() {
        assertEquals(mapOf("X" to 1), AlbumPlaythroughs.count(listOf(play(3, 0), play(1, 3), play(2, 6)), albums))
    }

    @Test fun unsortedInputIsSortedByStartTime() {
        assertEquals(mapOf("X" to 1), AlbumPlaythroughs.count(listOf(play(3, 6), play(1, 0), play(2, 3)), albums))
    }

    @Test fun aLongBreakStartsANewSession() {
        // Track 2 comes 100 minutes after track 1 ended: two half-listens do not add up.
        val r = AlbumPlaythroughs.count(listOf(play(1, 0), play(2, 100), play(3, 103)), albums)
        assertTrue(r.isEmpty())
    }

    @Test fun aShortPauseStaysOneSession() {
        val r = AlbumPlaythroughs.count(listOf(play(1, 0), play(2, 3 + 40), play(3, 46 + 3)), albums)
        assertEquals(mapOf("X" to 1), r)
    }

    @Test fun anotherAlbumInTheMiddleBreaksTheRun() {
        val r = AlbumPlaythroughs.count(listOf(play(1, 0), play(4, 3), play(2, 6), play(3, 9)), albums)
        assertTrue(r.isEmpty())
    }

    @Test fun anUnknownSongInTheMiddleBreaksTheRun() {
        val r = AlbumPlaythroughs.count(listOf(play(1, 0), play(99, 3), play(2, 6), play(3, 9)), albums)
        assertTrue(r.isEmpty())
    }

    @Test fun twoPlaythroughsCountTwice() {
        val first = listOf(play(1, 0), play(2, 3), play(3, 6))
        val second = listOf(play(1, 1_000), play(2, 1_003), play(3, 1_006))
        assertEquals(mapOf("X" to 2), AlbumPlaythroughs.count(first + second, albums))
    }

    @Test fun repeatingATrackDoesNotFinishTheAlbum() {
        assertTrue(AlbumPlaythroughs.count(listOf(play(1, 0), play(1, 3), play(1, 6), play(2, 9)), albums).isEmpty())
    }

    @Test fun singlesNeverCount() {
        assertTrue(AlbumPlaythroughs.count(listOf(play(6, 0)), albums).isEmpty())
    }

    @Test fun twoAlbumsBackToBackBothCount() {
        val plays = listOf(play(1, 0), play(2, 3), play(3, 6), play(4, 9), play(5, 12))
        val r = AlbumPlaythroughs.count(plays, albums)
        assertEquals(mapOf("X" to 1, "Y" to 1), r)
        assertEquals(2, AlbumPlaythroughs.albumsHeard(r))
    }

    @Test fun anAlbumScreenCanPassOnlyItsOwnTracks() {
        val only = mapOf(1L to "X", 2L to "X", 3L to "X")
        assertEquals(mapOf("X" to 1), AlbumPlaythroughs.count(listOf(play(1, 0), play(2, 3), play(3, 6)), only))
        // Songs of other albums are unknown to this map and break the run, as intended.
        assertTrue(AlbumPlaythroughs.count(listOf(play(1, 0), play(4, 3), play(2, 6), play(3, 9)), only).isEmpty())
    }
}

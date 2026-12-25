package de.yurtemre.sonora.shared.queue

import de.yurtemre.sonora.shared.model.AnalysisInfo
import de.yurtemre.sonora.shared.model.QueueEntry
import de.yurtemre.sonora.shared.model.Song
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShuffleFlowTest {
    private fun song(id: Long, energy: Double?, bpm: Double? = null, artist: String = "X$id") = Song(
        id = id, title = "t$id", artist = artist, album = "al", durationMs = 1000, filePath = "/p/$id",
        analysis = if (energy == null) AnalysisInfo() else AnalysisInfo(bpm = bpm, energy = energy, state = AnalysisInfo.STATE_DONE),
    )

    private fun library(random: Random, n: Int, artists: Int, analysed: Double = 1.0) = (1L..n).map { id ->
        song(
            id, if (random.nextDouble() < analysed) random.nextDouble() else null,
            if (random.nextInt(5) == 0) null else 60 + random.nextDouble() * 120, "A${random.nextInt(artists)}",
        )
    }

    private fun smooth(songs: List<Song>, after: Song? = null): List<Song> {
        val order = IntArray(songs.size) { it }
        ShuffleFlow.smooth(songs, ShuffleFlow.artistNumbers(songs, after), order, after)
        return order.map(songs::get)
    }

    private fun totalStep(l: List<Song>) = l.zipWithNext().sumOf { (a, b) -> ShuffleFlow.step(a, b) ?: 0.0 }
    private fun clashes(l: List<Song>) = l.zipWithNext().count { (a, b) -> a.artist == b.artist }

    @Test fun halfAndDoubleTempoCountAsTheSame() {
        assertEquals(0.0, ShuffleFlow.step(song(1, 0.5, 70.0), song(2, 0.5, 140.0))!!, 1e-9)
        assertTrue(ShuffleFlow.step(song(1, 0.5, 100.0), song(2, 0.5, 140.0))!! > 0.2)
    }

    @Test fun stepIsUnknownWithoutAnAnalysis() {
        assertNull(ShuffleFlow.step(song(1, 0.5), song(2, null)))
        val failed = song(3, 0.5).copy(analysis = AnalysisInfo(energy = 0.5, state = AnalysisInfo.STATE_FAILED))
        assertNull(ShuffleFlow.step(song(1, 0.5), failed))
    }

    @Test fun picksTheClosestOfTheNextSongs() {
        val l = smooth(listOf(song(1, 0.1), song(2, 0.9), song(3, 0.2), song(4, 0.8)))
        assertEquals(listOf(1L, 3L, 4L, 2L), l.map { it.id })
    }

    @Test fun theFirstSongFollowsTheOneThatIsPlaying() {
        val l = smooth(listOf(song(1, 0.1), song(2, 0.9)), after = song(9, 0.95))
        assertEquals(listOf(2L, 1L), l.map { it.id })
    }

    @Test fun anUnanalysedLibraryIsLeftAlone() {
        val songs = library(Random(1), 100, 10, analysed = 0.0)
        assertEquals(songs, smooth(songs))
    }

    @Test fun songsWithoutAnAnalysisKeepTheirPlace() {
        val songs = library(Random(2), 200, 40, analysed = 0.6)
        val out = smooth(songs)
        songs.forEachIndexed { i, s -> if (!s.analysis.isDone) assertEquals(s.id, out[i].id) }
    }

    @Test fun keepsEverySongNearItsPlaceAndNeverAddsAClash() {
        repeat(200) { seed ->
            val r = Random(seed)
            val songs = library(r, 2 + r.nextInt(80), 1 + r.nextInt(8), analysed = 0.8)
            val out = smooth(songs)
            assertEquals(songs.map { it.id }.toSet(), out.map { it.id }.toSet(), "seed $seed")
            assertEquals(songs.size, out.size)
            val place = songs.withIndex().associate { (i, s) -> s.id to i }
            out.forEachIndexed { i, s -> assertTrue(abs(i - place.getValue(s.id)) <= ShuffleFlow.WINDOW, "seed $seed: ${s.id} moved too far") }
            assertTrue(clashes(out) <= clashes(songs), "seed $seed: more back-to-back artists")
        }
    }

    @Test fun stepsGetClearlySmaller() {
        val songs = library(Random(3), 500, 100)
        val out = smooth(songs)
        assertTrue(totalStep(out) < totalStep(songs) * 0.7, "${totalStep(songs)} -> ${totalStep(out)}")
    }

    @Test fun smartShuffleUsesTheCurrentSongAndTheAnalysis() {
        val songs = library(Random(4), 100, 50) + song(500, 0.0, 90.0)
        val entries = songs.dropLast(1).map { QueueEntry(it.id, it.id) }
        val index = songs.associateBy { it.id }
        val plain = SmartShuffle.reorderEntries(entries, index, emptyMap(), 0, Random(6))
        val following = SmartShuffle.reorderEntries(entries, index, emptyMap(), 0, Random(6), afterSongId = 500)
        assertEquals(entries.toSet(), following.toSet())
        fun first(l: List<QueueEntry>) = ShuffleFlow.step(songs.last(), index.getValue(l.first().songId))!!
        assertTrue(first(following) <= first(plain))
        val energies = following.map { index.getValue(it.songId) }
        assertTrue(totalStep(energies) < totalStep(songs.dropLast(1)) * 0.8)
    }
}

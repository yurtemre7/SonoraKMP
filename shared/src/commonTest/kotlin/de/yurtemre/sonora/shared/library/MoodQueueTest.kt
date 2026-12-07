package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.AnalysisInfo
import de.yurtemre.sonora.shared.model.Song
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MoodQueueTest {
    private fun song(id: Long, bpm: Double? = 120.0, energy: Double? = 0.5, state: Int = AnalysisInfo.STATE_DONE) =
        Song(id, "t$id", "a", "b", 1000, "/m/$id.mp3", analysis = AnalysisInfo(bpm, 0.8, energy, state))

    @Test fun energyWindowIsInclusiveAtPlusMinusFifteenPercent() {
        val seed = song(1, energy = 0.50)
        assertTrue(MoodQueue.isSimilar(seed, song(2, energy = 0.64)))
        assertTrue(MoodQueue.isSimilar(seed, song(3, energy = 0.36)))
        assertFalse(MoodQueue.isSimilar(seed, song(4, energy = 0.66)))
        assertFalse(MoodQueue.isSimilar(seed, song(5, energy = 0.34)))
    }

    @Test fun bpmWindowIsTwelveAroundTheSeedItsHalfAndItsDouble() {
        val seed = song(1, bpm = 120.0)
        assertTrue(MoodQueue.isSimilar(seed, song(2, bpm = 132.0)))
        assertTrue(MoodQueue.isSimilar(seed, song(3, bpm = 108.0)))
        assertFalse(MoodQueue.isSimilar(seed, song(4, bpm = 133.0)))
        assertTrue(MoodQueue.isSimilar(seed, song(5, bpm = 60.0)))
        assertTrue(MoodQueue.isSimilar(seed, song(6, bpm = 70.0)))
        assertFalse(MoodQueue.isSimilar(seed, song(7, bpm = 80.0)))
        assertTrue(MoodQueue.isSimilar(song(8, bpm = 70.0), song(9, bpm = 140.0)))
        assertTrue(MoodQueue.isSimilar(song(8, bpm = 90.0), song(9, bpm = 180.0)))
    }

    @Test fun seedWithoutTempoMatchesOnEnergyAlone() {
        val seed = song(1, bpm = null)
        assertTrue(MoodQueue.isSimilar(seed, song(2, bpm = 200.0)))
        assertTrue(MoodQueue.isSimilar(seed, song(3, bpm = null)))
    }

    @Test fun candidateWithoutTempoDoesNotMatchASeedWithOne() {
        assertFalse(MoodQueue.isSimilar(song(1, bpm = 120.0), song(2, bpm = null)))
    }

    @Test fun unanalysedFailedSeedAndVirtualTracksNeverMatch() {
        val seed = song(1)
        assertFalse(MoodQueue.isSimilar(seed, song(2, state = AnalysisInfo.STATE_NEVER)))
        assertFalse(MoodQueue.isSimilar(seed, song(3, state = AnalysisInfo.STATE_FAILED, energy = null)))
        assertFalse(MoodQueue.isSimilar(seed, song(-4)))
        assertFalse(MoodQueue.isSimilar(seed, seed))
        assertFalse(MoodQueue.canSeed(song(5, state = AnalysisInfo.STATE_NEVER)))
        assertFalse(MoodQueue.canSeed(song(6, energy = null)))
        assertTrue(MoodQueue.canSeed(song(7, bpm = null)))
    }

    @Test fun queueStartsWithTheSeedAndHoldsOnlySimilarSongsOnce() {
        val seed = song(1)
        val library = listOf(seed, song(2), song(3, energy = 0.9), song(4, bpm = 60.0), song(5, bpm = 150.0), song(6))
        val queue = MoodQueue.build(seed, library, Random(1))
        assertEquals(1L, queue.first().id)
        assertEquals(setOf(1L, 2L, 4L, 6L), queue.map { it.id }.toSet())
        assertEquals(queue.size, queue.map { it.id }.toSet().size)
    }

    @Test fun queueIsCappedAtFiftyAndShuffled() {
        val seed = song(1)
        val library = listOf(seed) + (2L..200L).map { song(it) }
        val a = MoodQueue.build(seed, library, Random(1))
        val b = MoodQueue.build(seed, library, Random(2))
        assertEquals(MoodQueue.MAX_QUEUE, a.size)
        assertEquals(1L, a.first().id)
        assertTrue(a.map { it.id } != b.map { it.id })
        assertTrue(a.drop(1).map { it.id } != a.drop(1).map { it.id }.sorted())
    }

    @Test fun seedWithoutAnalysisGivesOnlyTheSeed() {
        val seed = song(1, state = AnalysisInfo.STATE_NEVER, energy = null)
        assertEquals(listOf(1L), MoodQueue.build(seed, listOf(seed, song(2))).map { it.id })
    }
}

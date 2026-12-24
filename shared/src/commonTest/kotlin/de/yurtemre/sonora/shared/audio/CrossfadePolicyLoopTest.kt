package de.yurtemre.sonora.shared.audio

import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CrossfadePolicyLoopTest {
    private fun song(id: Long) = Song(id, "t$id", "a$id", "b$id", 200_000, "/m/$id.flac")

    /** P-17: a section that repeats near the end of a song was left for the next song by the crossfade. */
    @Test fun aSectionThatRepeatsIsNotCrossfadedAway() {
        assertTrue(CrossfadePolicy.decide(5_000, song(1), song(2)).overlap)
        val looping = CrossfadePolicy.decide(5_000, song(1), song(2), sectionRepeats = true)
        assertEquals(CrossfadeDecision(false, CrossfadeSkipReason.SectionRepeats), looping)
    }
}

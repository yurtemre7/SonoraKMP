package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals

class PodcastRuleTest {
    private fun song(id: Long, minutes: Int) = Song(id, "t$id", "a", "al", minutes * 60_000L, "/m/$id.mp3")
    private val short = song(1, 3)
    private val long = song(2, 25)

    private fun PodcastRule.sees(song: Song) = isPodcast(song) to isUnchecked(song)

    @Test fun theLengthIsAFirstGuess() {
        assertEquals(false to false, PodcastRule(minutes = 20).sees(short))
        assertEquals(true to true, PodcastRule(minutes = 20).sees(long))
        assertEquals(false to false, PodcastRule(minutes = 45).sees(long))
        assertEquals(false to false, PodcastRule(minutes = 0).sees(long))
    }

    @Test fun theUsersChoiceWinsWhateverTheLengthAndTheSetting() {
        val choices = mapOf(short.filePath to true, long.filePath to false)
        for (minutes in listOf(0, 10, 45)) {
            assertEquals(true to false, PodcastRule(choices, minutes).sees(short))
            assertEquals(false to false, PodcastRule(choices, minutes).sees(long))
        }
        assertEquals(true to false, PodcastRule(mapOf(long.filePath to true), 20).sees(long)) // confirmed
    }

    @Test fun theTracksOfACueSheetStaySongs() {
        val track = song(-7, 30)
        assertEquals(false to false, PodcastRule(mapOf(track.filePath to true), 20).sees(track))
    }
}

package de.yurtemre.sonora.playback

import de.yurtemre.sonora.playback.SessionCommands.PlaybackErrorEvent
import org.junit.Assert.assertEquals
import org.junit.Test

/** P-18: a song that does not play was skipped without a word. */
class PlaybackErrorNoticeTest {
    private fun event(id: Long, inARow: Int, stopped: Boolean = false) = PlaybackErrorEvent(id, 7, 2005, stopped, inARow)
    private fun shown(vararg events: PlaybackErrorEvent?): List<Long> {
        val notices = PlaybackErrorNotices()
        return events.mapNotNull { notices.next(it)?.id }
    }

    @Test fun eachRunOfErrorsIsToldOnce() =
        assertEquals(listOf(1L, 4L), shown(null, event(1, 1), event(1, 1), event(2, 2), event(3, 3), event(4, 1)))

    @Test fun theEndOfPlaybackIsAlwaysTold() =
        assertEquals(listOf(1L, 3L), shown(null, event(1, 1), event(2, 2), event(3, 3, stopped = true)))

    /** The app connects again after a while: the error of an hour ago is no news. */
    @Test fun anErrorFromBeforeTheAppWasOpenedIsNotNews() = assertEquals(listOf(5L), shown(event(4, 1), event(4, 1), event(5, 1)))
}

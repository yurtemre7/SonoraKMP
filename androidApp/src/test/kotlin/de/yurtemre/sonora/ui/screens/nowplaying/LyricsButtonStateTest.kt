package de.yurtemre.sonora.ui.screens.nowplaying

import de.yurtemre.sonora.ui.screens.nowplaying.LyricsButtonState.Full
import de.yurtemre.sonora.ui.screens.nowplaying.LyricsButtonState.Off
import de.yurtemre.sonora.ui.screens.nowplaying.LyricsButtonState.OnCover
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** D-120: the Lyrics button's three states and its tap order. */
class LyricsButtonStateTest {
    @Test fun tapsCycleOffOnCoverFullOff() {
        val player = NowPlayingView.Player
        assertEquals(OnCover, Off.next(player, hasCover = true))
        assertEquals(Full, OnCover.next(player, hasCover = true))
        assertEquals(Off, Full.next(NowPlayingView.Lyrics, hasCover = true))
    }

    @Test fun withoutACoverItHasTwoStates() {
        assertEquals(Full, Off.next(NowPlayingView.Player, hasCover = false))
        assertEquals(Off, Full.next(NowPlayingView.Lyrics, hasCover = false))
    }

    @Test fun fromUpNextOrRelatedItOpensTheFullView() {
        assertEquals(Full, Off.next(NowPlayingView.UpNext, hasCover = true))
        assertEquals(Full, Off.next(NowPlayingView.Related, hasCover = true))
    }

    @Test fun stateFollowsTheViewAndTheCoverFlag() {
        assertEquals(Off, LyricsButtonState.of(NowPlayingView.Player, lyricsOnArt = false, hasCover = true))
        assertEquals(OnCover, LyricsButtonState.of(NowPlayingView.Player, lyricsOnArt = true, hasCover = true))
        assertEquals(Full, LyricsButtonState.of(NowPlayingView.Lyrics, lyricsOnArt = false, hasCover = true))
        assertEquals(Off, LyricsButtonState.of(NowPlayingView.UpNext, lyricsOnArt = false, hasCover = true))
        // A leftover from a cover style never shows "on cover" in Minimalist.
        assertEquals(Off, LyricsButtonState.of(NowPlayingView.Player, lyricsOnArt = true, hasCover = false))
    }

    @Test fun eachStateMapsBackToItsViewAndFlag() {
        for (s in LyricsButtonState.entries) {
            assertEquals(s, LyricsButtonState.of(s.view, s.onCover, hasCover = true))
        }
        assertTrue(OnCover.onCover)
        assertFalse(Full.onCover)
        assertEquals(NowPlayingView.Lyrics, Full.view)
    }
}

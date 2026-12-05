package de.yurtemre.sonora.tile

import de.yurtemre.sonora.widget.WidgetState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTileModelTest {
    @Test
    fun playingShowsTitleAndIsActive() {
        val m = PlaybackTileModel.from(WidgetState(true, "Song", "Artist", null, true), "Sonora")
        assertEquals("Song", m.label)
        assertEquals("Artist", m.subtitle)
        assertTrue(m.active)
        assertEquals(TileAction.TogglePlayback, m.action)
    }

    @Test
    fun pausedKeepsIdleLabelAndResumes() {
        val m = PlaybackTileModel.from(WidgetState(true, "Song", "Artist", null, false), "Sonora")
        assertEquals("Sonora", m.label)
        assertEquals("Song", m.subtitle)
        assertFalse(m.active)
        assertEquals(TileAction.TogglePlayback, m.action)
    }

    @Test
    fun nothingLoadedOpensTheApp() {
        val m = PlaybackTileModel.from(WidgetState.EMPTY, "Sonora")
        assertEquals("Sonora", m.label)
        assertNull(m.subtitle)
        assertFalse(m.active)
        assertEquals(TileAction.OpenApp, m.action)
    }

    @Test
    fun blankTitleFallsBackToIdleLabel() {
        val m = PlaybackTileModel.from(WidgetState(true, " ", null, null, true), "Sonora")
        assertEquals("Sonora", m.label)
        assertNull(m.subtitle)
    }
}

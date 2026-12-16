package de.yurtemre.sonora.ui.screens.settings.appearance

import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.shared.model.PlayerBackdrop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StylePreviewLogicTest {
    @Test
    fun everyStyleHasAPageAndMapsBack() {
        NowPlayingStyle.entries.forEach { assertEquals(it, StylePreviewPaging.styleAt(StylePreviewPaging.pageOf(it))) }
        assertEquals(NowPlayingStyle.entries.size, StylePreviewPaging.styles.size)
    }

    @Test
    fun pageIndexIsClamped() {
        assertEquals(NowPlayingStyle.entries.first(), StylePreviewPaging.styleAt(-3))
        assertEquals(NowPlayingStyle.entries.last(), StylePreviewPaging.styleAt(99))
    }

    @Test
    fun onlyTheSavedStyleIsMarked() {
        val saved = NowPlayingStyle.Spotlight
        val marked = StylePreviewPaging.styles.indices.filter { StylePreviewPaging.isSaved(it, saved) }
        assertEquals(listOf(StylePreviewPaging.pageOf(saved)), marked)
    }

    @Test
    fun neighbourStopsAtBothEnds() {
        assertNull(StylePreviewPaging.neighbour(0, -1))
        assertNull(StylePreviewPaging.neighbour(StylePreviewPaging.styles.lastIndex, 1))
        assertEquals(1, StylePreviewPaging.neighbour(0, 1))
    }

    @Test
    fun coverLedStylesKeepTheSavedBackdrop() {
        assertEquals(PlayerBackdrop.Tint, StylePreviewPaging.backdropToSave(NowPlayingStyle.Magazine, PlayerBackdrop.Aurora, PlayerBackdrop.Tint))
        assertEquals(PlayerBackdrop.Aurora, StylePreviewPaging.backdropToSave(NowPlayingStyle.Modern, PlayerBackdrop.Aurora, PlayerBackdrop.Tint))
    }

    @Test
    fun useChangesOnlyWhenSomethingDiffers() {
        assertFalse(StylePreviewPaging.changes(NowPlayingStyle.Modern, PlayerBackdrop.Tint, NowPlayingStyle.Modern, PlayerBackdrop.Tint))
        assertTrue(StylePreviewPaging.changes(NowPlayingStyle.Modern, PlayerBackdrop.Blur, NowPlayingStyle.Modern, PlayerBackdrop.Tint))
        assertTrue(StylePreviewPaging.changes(NowPlayingStyle.Polaroid, PlayerBackdrop.Tint, NowPlayingStyle.Modern, PlayerBackdrop.Tint))
        // A cover-led style ignores the previewed background.
        assertFalse(StylePreviewPaging.changes(NowPlayingStyle.Poster, PlayerBackdrop.Blur, NowPlayingStyle.Poster, PlayerBackdrop.Tint))
    }

    @Test
    fun depthShrinksFadesAndRoundsNeighbours() {
        assertEquals(1f, StylePreviewDepth.scale(0f, false), 0f)
        assertEquals(StylePreviewDepth.NEIGHBOUR_SCALE, StylePreviewDepth.scale(-1f, false), 1e-6f)
        assertEquals(StylePreviewDepth.NEIGHBOUR_SCALE, StylePreviewDepth.scale(3f, false), 1e-6f)
        assertEquals(StylePreviewDepth.NEIGHBOUR_ALPHA, StylePreviewDepth.alpha(1f, false), 1e-6f)
        assertEquals(10f, StylePreviewDepth.cornerRadius(0.5f, 20f), 1e-6f)
    }

    @Test
    fun reduceMotionCrossfadesWithoutMoving() {
        assertEquals(1f, StylePreviewDepth.scale(1f, true), 0f)
        assertEquals(0f, StylePreviewDepth.alpha(1f, true), 0f)
        assertEquals(0.5f, StylePreviewDepth.alpha(0.5f, true), 1e-6f)
        assertEquals(0f, StylePreviewDepth.coverShift(1f, 1000f, true), 0f)
        assertEquals(180f, StylePreviewDepth.coverShift(1f, 1000f, false), 1e-3f)
    }
}

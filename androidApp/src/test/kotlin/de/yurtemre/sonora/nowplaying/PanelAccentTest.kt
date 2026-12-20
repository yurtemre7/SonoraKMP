package de.yurtemre.sonora.ui.screens.nowplaying

import de.yurtemre.sonora.ui.components.backdrop.CoverGrid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * D-119: in the Lyrics, Up next and Related views the accent is judged against what is really behind the controls
 * (the panel veil over the cover layer where the controls stand), not against every cell of the cover.
 */
class PanelAccentTest {
    // Light theme with a teal accent, as in the owner's recording.
    private val surface = 0xFFF4FBFA.toInt()
    private val onSurface = 0xFF161D1D.toInt()
    private val onSurfaceVariant = 0xFF3F4948.toInt()
    private val primary = 0xFF006A6A.toInt()
    private val onPrimary = 0xFFFFFFFF.toInt()
    private val inversePrimary = 0xFF4CDADA.toInt()

    // A frosty cover: deep blue in the upper half, pale ice in the lower half (where the controls are).
    private val deep = 0xFF0E4A78.toInt()
    private val mid = 0xFF3C82B4.toInt()
    private val ice = 0xFFD8ECF6.toInt()
    private val frost = 0xFFEFF7FB.toInt()
    private val grid = CoverGrid(2, 4, intArrayOf(deep, mid, mid, deep, ice, frost, frost, ice), 1f)

    private val w = 400f
    private val h = 800f

    /** What rememberCoverScrims gives Poster for the layer under the controls (title measured at 60%). */
    private fun posterLayerUnder(): List<Int> {
        val plan = CoverBands.plan(CoverMode.Poster, false, w, h, 0.6f, null, null)
        val top = CoverBands.bandCovers(grid, plan.viewAspect, plan.header)
        val text = CoverBands.bandCovers(grid, plan.viewAspect, plan.text)
        val r = CoverScrimMath.regions(top, text, surface, onSurface, onSurfaceVariant)
        return text.map { CoverSchemeMath.over(CoverSchemeMath.withAlpha(surface, r.bottomPeak), it) }
    }

    private fun panelVeil(plan: CoverBands.PanelPlan): Float =
        CoverScrimMath.regions(plan.covers, plan.covers, surface, onSurface, onSurfaceVariant).bottomPeak

    private fun accent(unders: List<Int>) =
        CoverSchemeMath.colors(onSurface, onSurfaceVariant, unders, primary, onPrimary, inversePrimary).primary

    @Test
    fun playerKeepsTheTealAccent() {
        assertEquals(primary or 0xFF000000.toInt(), accent(posterLayerUnder()))
    }

    @Test
    fun judgingTheAccentOnEveryCoverCellLosesItInThePanel() {
        // The old rule: the veil over every cell of the cover, so the deep blue at the top (never behind a control) wins.
        val plan = CoverBands.panelPlan(CoverMode.Poster, grid, w, h, surface, null)
        val veil = panelVeil(plan)
        val everyCell = plan.covers.map { CoverSchemeMath.over(CoverSchemeMath.withAlpha(surface, veil), it) }
        assertNotEquals(primary or 0xFF000000.toInt(), accent(everyCell))
    }

    @Test
    fun panelKeepsTheTealAccentOverTheVeilWhereTheControlsAre() {
        val plan = CoverBands.panelPlan(CoverMode.Poster, grid, w, h, surface, null)
        val veil = panelVeil(plan)
        val unders = CoverSchemeMath.panelControlsUnder(posterLayerUnder(), plan.covers, surface, veil)
        unders.forEach { assertTrue(SplitToneMath.contrast(primary, it) >= CoverSchemeMath.ACCENT_CONTRAST) }
        assertEquals(primary or 0xFF000000.toInt(), accent(unders))
    }

    @Test
    fun panelControlsUnderIsTheVeilOverTheLayer() {
        val layer = listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        val out = CoverSchemeMath.panelControlsUnder(layer, listOf(0xFF123456.toInt()), 0xFFFFFFFF.toInt(), 0.5f)
        assertEquals(2, out.size)
        assertEquals(0xFF808080.toInt(), out[0])
        assertEquals(0xFFFFFFFF.toInt(), out[1])
        // An opaque veil leaves only the surface.
        assertEquals(listOf(surface or 0xFF000000.toInt()), CoverSchemeMath.panelControlsUnder(listOf(0xFF000000.toInt()), emptyList(), surface, 1f))
    }

    @Test
    fun withoutTheLayerEveryCellCounts() {
        val all = listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        assertEquals(CoverSchemeMath.panelControlsUnder(null, all, surface, 0.6f), CoverSchemeMath.panelControlsUnder(emptyList(), all, surface, 0.6f))
        assertEquals(2, CoverSchemeMath.panelControlsUnder(null, all, surface, 0.6f).size)
    }

    @Test
    fun aGenuineFailStillFallsBack() {
        // A dark layer under the controls and a light veil that stays weak: teal does not reach 3:1, so it is not kept.
        val unders = CoverSchemeMath.panelControlsUnder(listOf(0xFF0A3A3A.toInt()), emptyList(), surface, 0.35f)
        assertTrue(SplitToneMath.contrast(primary, unders.single()) < CoverSchemeMath.ACCENT_CONTRAST)
        assertNotEquals(primary or 0xFF000000.toInt(), accent(unders))
    }

    @Test
    fun splitTonePanelCountsTheCoverCellsOfItsFadeBand() {
        // The panel views have no opaque tone field under the controls, only the layer's fade: the cover at its lower edge counts.
        val tone = 0xFFE3F1F4.toInt()
        val dark = 0xFF0A2A40.toInt()
        val g = CoverGrid(1, 4, intArrayOf(frost, frost, ice, dark), 1f)
        val under = CoverBands.splitTonePanelLayerUnder(g, w, h, tone, FADE_START)
        assertTrue(under.contains(tone))
        assertTrue(under.contains(dark))
        // The top of the cover, above the fade band, is never behind a control.
        val top = CoverBands.splitTonePanelLayerUnder(CoverGrid(1, 4, intArrayOf(dark, frost, frost, frost), 1f), w, h, tone, FADE_START)
        assertTrue(!top.contains(dark))
        // A dark patch in the fade band is a genuine fail for teal under a light veil, so the fallback is used.
        val unders = CoverSchemeMath.panelControlsUnder(under, emptyList(), surface, 0.35f)
        assertNotEquals(primary or 0xFF000000.toInt(), accent(unders))
    }
}

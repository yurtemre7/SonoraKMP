package de.yurtemre.sonora.ui.screens.nowplaying

import de.yurtemre.sonora.shared.model.CornerPalette
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverStylesTest {
    private val newStyles = listOf(NowPlayingStyle.Magazine, NowPlayingStyle.Spotlight, NowPlayingStyle.SplitTone, NowPlayingStyle.Polaroid)

    @Test
    fun newStylesAreCoverLed() {
        newStyles.forEach { assertTrue(it.name, it.isCoverLed) }
        listOf(NowPlayingStyle.Modern, NowPlayingStyle.Vinyl, NowPlayingStyle.Minimalist).forEach { assertFalse(it.name, it.isCoverLed) }
    }

    @Test
    fun landscapeFallsBackToPosterForEveryCoverLedStyle() {
        NowPlayingStyle.entries.filter { it.isCoverLed }.forEach { assertEquals(it.name, CoverMode.Poster, coverMode(it, landscape = true)) }
        NowPlayingStyle.entries.filter { !it.isCoverLed }.forEach { assertEquals(it.name, CoverMode.None, coverMode(it, landscape = true)) }
    }

    @Test
    fun portraitModesDiffer() {
        val modes = newStyles.map { coverMode(it, landscape = false) }
        assertEquals(modes.toSet().size, modes.size)
        assertTrue(modes.none { it == CoverMode.None || it == CoverMode.Poster })
    }

    @Test
    fun backdropIsIgnoredWhereTheCoverPaintsTheScreen() {
        assertTrue(NowPlayingStyle.Poster.ignoresBackdrop)
        newStyles.forEach { assertTrue(it.name, it.ignoresBackdrop) }
        assertFalse(NowPlayingStyle.Modern.ignoresBackdrop)
        assertFalse(NowPlayingStyle.Gallery.ignoresBackdrop)
    }

    @Test
    fun panelViewsKeepEachStylesOwnCoverLayerExceptPortraitGallery() {
        // The panel views use the layer the player shows: coverMode() is the only source, so a style cannot change when Lyrics opens.
        val portrait = mapOf(
            NowPlayingStyle.Poster to CoverMode.Poster, NowPlayingStyle.Cinema to CoverMode.Cinema, NowPlayingStyle.Gallery to CoverMode.None,
            NowPlayingStyle.Magazine to CoverMode.Magazine, NowPlayingStyle.Spotlight to CoverMode.Spotlight,
            NowPlayingStyle.SplitTone to CoverMode.SplitTone, NowPlayingStyle.Polaroid to CoverMode.Polaroid,
        )
        NowPlayingStyle.entries.filter { it.isCoverLed }.forEach {
            assertEquals(it.name, portrait.getValue(it), coverMode(it, landscape = false))
            assertEquals(it.name, CoverMode.Poster, coverMode(it, landscape = true))
        }
        assertEquals(CoverMode.SplitTone, coverMode(NowPlayingStyle.SplitTone, landscape = false))
        assertEquals(CoverMode.Polaroid, coverMode(NowPlayingStyle.Polaroid, landscape = false))
    }

    @Test
    fun onlyCoverLedStylesAndMinimalistHaveTheirOwnPanelLayout() {
        NowPlayingStyle.entries.forEach {
            assertEquals(it.name, it.isCoverLed || it == NowPlayingStyle.Minimalist, it.hasOwnPanelLayout)
        }
        assertFalse(NowPlayingStyle.Modern.hasOwnPanelLayout)
        assertFalse(NowPlayingStyle.Vinyl.hasOwnPanelLayout)
    }
}

/** The three theme situations the cover-led styles follow: light, dark and dark with AMOLED. */
private data class TestTheme(val name: String, val surface: Int, val onSurface: Int, val onSurfaceVariant: Int)

private val LightTheme = TestTheme("light", 0xFFFEF7FF.toInt(), 0xFF1D1B20.toInt(), 0xFF49454F.toInt())
private val DarkTheme = TestTheme("dark", 0xFF141218.toInt(), 0xFFE6E0E9.toInt(), 0xFFCAC4D0.toInt())
private val AmoledTheme = TestTheme("amoled", 0xFF000000.toInt(), 0xFFE6E0E9.toInt(), 0xFFCAC4D0.toInt())
private val AllThemes = listOf(LightTheme, DarkTheme, AmoledTheme)

private val Covers = listOf(0xFF000000, 0xFF202020, 0xFF808080, 0xFFB0B0B0, 0xFFF2F2F2, 0xFFFFFFFF, 0xFFE53935, 0xFFFFEB3B, 0xFF1E88E5, 0xFF43A047, 0xFFFF9800)
    .map { it.toInt() }

class CoverScrimMathTest {
    private fun contrastAt(t: TestTheme, cover: Int, alpha: Float, text: Int = t.onSurface) =
        CoverScrimMath.contrastOver(text, t.surface, alpha, cover)

    @Test
    fun brightCoverInLightThemeNeedsOnlyTheMinimumScrim() {
        val a = CoverScrimMath.minScrimAlpha(0xFFF2F2F2.toInt(), LightTheme.surface, LightTheme.onSurface)
        assertEquals(CoverScrimMath.MIN_ALPHA, a, 0f)
        assertTrue(contrastAt(LightTheme, 0xFFF2F2F2.toInt(), a) >= 4.5)
    }

    @Test
    fun darkCoverInLightThemeNeedsAStrongScrimThatJustReachesAa() {
        val cover = 0xFF202020.toInt()
        val a = CoverScrimMath.minScrimAlpha(cover, LightTheme.surface, LightTheme.onSurface)
        assertTrue("alpha $a", a > 0.4f && a <= CoverScrimMath.MAX_ALPHA)
        assertTrue(contrastAt(LightTheme, cover, a) >= 4.5)
        assertTrue(contrastAt(LightTheme, cover, a - 0.02f) < 4.5)
    }

    @Test
    fun brightCoverInDarkThemeNeedsAStrongScrim() {
        val cover = 0xFFF2F2F2.toInt()
        val a = CoverScrimMath.minScrimAlpha(cover, DarkTheme.surface, DarkTheme.onSurface)
        assertTrue("alpha $a", a > 0.5f)
        assertTrue(contrastAt(DarkTheme, cover, a) >= 4.5)
    }

    @Test
    fun amoledScrimIsBlackAndStillMeetsAa() {
        for (cover in Covers) {
            val a = CoverScrimMath.minScrimAlpha(cover, AmoledTheme.surface, AmoledTheme.onSurface)
            assertTrue(a in CoverScrimMath.MIN_ALPHA..CoverScrimMath.MAX_ALPHA)
            assertTrue("cover ${cover.toUInt().toString(16)}", contrastAt(AmoledTheme, cover, a) >= 4.5)
        }
    }

    @Test
    fun bisectionFindsTheSameAlphaAsTheLinearSearch() {
        val grey = (0..255 step 15).map { (0xFF shl 24) or (it shl 16) or (it shl 8) or it }
        val colours = Covers + grey + listOf(0xFF0000FF.toInt(), 0xFFFF00FF.toInt(), 0xFF00FFFF.toInt(), 0xFF7F7F00.toInt())
        for (t in AllThemes) for (cover in colours) for (text in listOf(t.onSurface, t.onSurfaceVariant)) {
            val fast = CoverScrimMath.solve(cover, t.surface, text)
            val slow = CoverScrimMath.solveLinear(cover, t.surface, text)
            assertEquals("${t.name} ${cover.toUInt().toString(16)}", slow.alpha, fast.alpha, 0.0011f)
            assertEquals(slow.reached, fast.reached)
        }
    }

    @Test
    fun theLuminanceTableIsExactlyTheWcagFormula() {
        fun linear(c: Int): Double { val v = c / 255.0; return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4) }
        for (c in 0..255) {
            assertEquals(0.2126 * linear(c) + 0.7152 * linear(255 - c) + 0.0722 * linear(c / 2), SplitToneMath.luminance((c shl 16) or ((255 - c) shl 8) or (c / 2)), 0.0)
        }
    }

    @Test
    fun oneListForBothBandsIsSolvedLikeTwo() {
        val a = Covers.toList()
        for (t in AllThemes) {
            val r = CoverScrimMath.regions(a, a, t.surface, t.onSurface, t.onSurfaceVariant)
            val other = CoverScrimMath.regions(a, a.reversed(), t.surface, t.onSurface, t.onSurfaceVariant) // the order does not matter
            assertEquals(t.name, other, r)
        }
    }

    @Test
    fun solvedAlphaAlwaysReachesAaForEveryThemeAndCover() {
        for (t in AllThemes) for (cover in Covers) {
            val a = CoverScrimMath.minScrimAlpha(cover, t.surface, t.onSurface)
            assertTrue(a in CoverScrimMath.MIN_ALPHA..CoverScrimMath.MAX_ALPHA)
            assertTrue("${t.name} ${cover.toUInt().toString(16)}", contrastAt(t, cover, a) >= 4.5)
        }
    }

    @Test
    fun regionAlphaServesTheWorstCorner() {
        val bright = 0xFFF2F2F2.toInt()
        val dark = 0xFF202020.toInt()
        val both = CoverScrimMath.regionAlpha(listOf(bright, dark), LightTheme.surface, LightTheme.onSurface)
        assertEquals(CoverScrimMath.minScrimAlpha(dark, LightTheme.surface, LightTheme.onSurface), both, 0f)
    }

    @Test
    fun artistLineKeepsOnSurfaceVariantOnlyWhenItReadsElseOnSurface() {
        val easy = CoverScrimMath.plan(listOf(0xFFF2F2F2.toInt()), LightTheme.surface, LightTheme.onSurface, LightTheme.onSurfaceVariant)
        assertEquals(LightTheme.onSurfaceVariant, easy.secondary)
        assertTrue(contrastAt(LightTheme, 0xFFF2F2F2.toInt(), easy.alpha, easy.secondary) >= 4.5)
        // A variant that is almost the scrim colour cannot reach AA: fall back to onSurface.
        val weak = 0xFFE0E0E0.toInt()
        val hard = CoverScrimMath.plan(listOf(0xFF808080.toInt()), LightTheme.surface, LightTheme.onSurface, weak)
        assertEquals(LightTheme.onSurface, hard.secondary)
        assertTrue(contrastAt(LightTheme, 0xFF808080.toInt(), hard.alpha) >= 4.5)
    }

    @Test
    fun regionsStayInRangeAndPickIconsFromTheColourUnderTheBars() {
        val bright = listOf(0xFFF2F2F2.toInt())
        val light = CoverScrimMath.regions(bright, bright, LightTheme.surface, LightTheme.onSurface, LightTheme.onSurfaceVariant)
        assertTrue(CoverScrimMath.prefersDarkIcons(light.statusBackground))
        assertTrue(CoverScrimMath.prefersDarkIcons(light.navBackground))
        val dark = CoverScrimMath.regions(bright, bright, DarkTheme.surface, DarkTheme.onSurface, DarkTheme.onSurfaceVariant)
        assertFalse(CoverScrimMath.prefersDarkIcons(dark.statusBackground))
        assertFalse(CoverScrimMath.prefersDarkIcons(dark.navBackground))
        for (r in listOf(light, dark)) assertTrue(r.topPeak in CoverScrimMath.MIN_ALPHA..CoverScrimMath.MAX_ALPHA && r.bottomPeak in CoverScrimMath.MIN_ALPHA..CoverScrimMath.MAX_ALPHA)
    }

    @Test
    fun theHeaderGetsItsOwnSecondaryColour() {
        // The header band is bright, the text band is hard: each region decides on its own whether onSurfaceVariant reads.
        val r = CoverScrimMath.regions(listOf(0xFFF2F2F2.toInt()), listOf(0xFF808080.toInt()), LightTheme.surface, LightTheme.onSurface, 0xFFE0E0E0.toInt())
        assertEquals(LightTheme.onSurface, r.secondary)
        for (t in AllThemes) for (c in Covers) {
            val x = CoverScrimMath.regions(listOf(c), listOf(c), t.surface, t.onSurface, t.onSurfaceVariant)
            assertTrue(contrastAt(t, c, x.topPeak, x.topSecondary) >= 4.5)
            assertTrue(contrastAt(t, c, x.bottomPeak, x.secondary) >= 4.5)
        }
    }

    @Test
    fun anUnknownCoverGetsAStrongScrimThatServesBothExtremes() {
        // While the grid loads the covers are black and white, so the first scrim is strong rather than weak.
        for (t in AllThemes) {
            val r = CoverScrimMath.regions(CoverBands.UNKNOWN_COVERS, CoverBands.UNKNOWN_COVERS, t.surface, t.onSurface, t.onSurfaceVariant)
            for (c in CoverBands.UNKNOWN_COVERS) assertTrue(t.name, contrastAt(t, c, r.bottomPeak) >= 4.5)
        }
    }

    @Test
    fun anUnreachableTargetReturnsTheMaximumWithAFlag() {
        // Grey text on a grey surface can never reach 4.5:1 however strong the scrim.
        val grey = 0xFF808080.toInt()
        val s = CoverScrimMath.solve(0xFF808080.toInt(), grey, 0xFF858585.toInt())
        assertFalse(s.reached)
        assertEquals(CoverScrimMath.MAX_ALPHA, s.alpha, 0f)
        assertFalse(CoverScrimMath.regionSolution(listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), grey, 0xFF858585.toInt()).reached)
        val r = CoverScrimMath.regions(listOf(0xFF000000.toInt()), listOf(0xFF000000.toInt()), grey, 0xFF858585.toInt(), 0xFF858585.toInt())
        assertFalse(r.reached)
        assertEquals(CoverScrimMath.MAX_ALPHA, r.bottomPeak, 0f)
        // A sane theme reaches it.
        assertTrue(CoverScrimMath.solve(0xFF808080.toInt(), LightTheme.surface, LightTheme.onSurface).reached)
    }
}

class CoverBandsTest {
    private val eps = 1e-5f

    @Test
    fun aTallViewShowsTheMiddleOfASquareCover() {
        // A phone at 9:19.5 crops a square cover to about 46% of its width.
        val w = CoverBands.cropWindow(1f, 9f / 19.5f)
        assertEquals(0f, w.top, eps)
        assertEquals(1f, w.bottom, eps)
        assertEquals(9f / 19.5f, w.width, eps)
        assertEquals(0.5f, (w.left + w.right) / 2f, eps)
    }

    @Test
    fun aWideViewShowsTheMiddleBandOfASquareCover() {
        val w = CoverBands.cropWindow(1f, 2f)
        assertEquals(0f, w.left, eps)
        assertEquals(1f, w.right, eps)
        assertEquals(0.5f, w.height, eps)
        assertEquals(0.25f, w.top, eps)
    }

    @Test
    fun aMatchingAspectShowsEverything() {
        assertEquals(FractionRect.FULL, CoverBands.cropWindow(1f, 1f))
        assertEquals(FractionRect.FULL, CoverBands.cropWindow(0f, 1f))
    }

    @Test
    fun bandsMapBackThroughTheCropWindow() {
        val w = CoverBands.cropWindow(1f, 0.5f) // shows x in 0.25..0.75
        val src = CoverBands.toSource(w, FractionRect(0f, 0.5f, 1f, 1f))
        assertEquals(0.25f, src.left, eps)
        assertEquals(0.75f, src.right, eps)
        assertEquals(0.5f, src.top, eps)
        assertEquals(1f, src.bottom, eps)
        val half = CoverBands.toSource(w, FractionRect(0.5f, 0f, 1f, 1f))
        assertEquals(0.5f, half.left, eps)
        assertEquals(0.75f, half.right, eps)
    }

    /** 4 columns x 1 row: black, black, white, white (a cover whose bright half is on the right). */
    private fun halves() = de.yurtemre.sonora.ui.components.backdrop.CoverGrid(
        4, 1, intArrayOf(0xFF000000.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()), 1f,
    )

    @Test
    fun cornersThatAreCroppedAwayDoNotCount() {
        // Portrait view of a square cover: only the middle half (columns 1 and 2) is on screen.
        val covers = CoverBands.bandCovers(halves(), 0.5f, FractionRect.FULL)
        assertEquals(listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), covers)
        // The left third of the screen shows only the black middle-left column: no white in that band.
        val left = CoverBands.bandCovers(halves(), 0.5f, FractionRect(0f, 0f, 0.4f, 1f))
        assertEquals(listOf(0xFF000000.toInt()), left)
        val right = CoverBands.bandCovers(halves(), 0.5f, FractionRect(0.6f, 0f, 1f, 1f))
        assertEquals(listOf(0xFFFFFFFF.toInt()), right)
    }

    private fun grid(cols: Int, rows: Int, vararg argb: Int) =
        de.yurtemre.sonora.ui.components.backdrop.CoverGrid(cols, rows, argb, 1f)

    @Test
    fun fullViewCoversKeepEveryExtremeEvenASingleCell() {
        // One white cell among 15 greys: extremes() would set it aside, the full view must not (a lyric line can land on it).
        val grey = 0xFF808080.toInt()
        val white = 0xFFFFFFFF.toInt()
        val g = grid(4, 4, *IntArray(16) { if (it == 5) white else grey })
        assertEquals(listOf(grey), CoverBands.bandCovers(g, 1f, FractionRect.FULL))
        assertEquals(setOf(grey, white), CoverBands.fullViewCovers(g, 1f).toSet())
        assertEquals(CoverBands.UNKNOWN_COVERS, CoverBands.fullViewCovers(null, 1f))
    }

    @Test
    fun fullViewCoversOnlyCountWhatTheCropShows() {
        // Portrait view of a square cover: the outer columns are cropped away.
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val g = grid(4, 1, white, black, black, white)
        assertEquals(listOf(black), CoverBands.fullViewCovers(g, 0.5f))
        assertEquals(setOf(black, white), CoverBands.fullViewCovers(g, 1f).toSet())
    }

    @Test
    fun fullViewCoversAreEveryDistinctCellNotJustTheLuminanceExtremes() {
        val a = 0xFF404040.toInt()
        val blue = 0xFF0000FF.toInt()
        val c = 0xFFE0E0E0.toInt()
        val covers = CoverBands.fullViewCovers(grid(3, 3, a, blue, a, c, blue, c, a, blue, c), 1f)
        assertEquals(3, covers.size)
        assertEquals(setOf(a, blue, c), covers.toSet())
    }

    @Test
    fun aSaturatedMidLuminanceCellStillReachesAa() {
        // Light theme: with only the luminance extremes (#404040, #E0E0E0) the solved alpha was 0.37, which gives 3.59:1 over pure blue.
        val a = 0xFF404040.toInt()
        val blue = 0xFF0000FF.toInt()
        val c = 0xFFE0E0E0.toInt()
        val covers = CoverBands.fullViewCovers(grid(3, 1, a, blue, c), 3f)
        assertTrue(covers.contains(blue))
        val r = CoverScrimMath.regions(covers, covers, LightTheme.surface, LightTheme.onSurface, LightTheme.onSurfaceVariant)
        assertTrue(r.reached)
        for (cover in covers) {
            assertTrue("${cover.toUInt().toString(16)}", CoverScrimMath.contrastOver(LightTheme.onSurface, LightTheme.surface, r.bottomPeak, cover) >= 4.5)
        }
        assertTrue(CoverScrimMath.contrastOver(LightTheme.onSurface, LightTheme.surface, 0.37f, blue) < 4.5)
    }

    @Test
    fun translationLinesOverACoverUseTheSolvedSecondaryColourOpaque() {
        val variant = androidx.compose.ui.graphics.Color(0xFF49454F)
        val line = androidx.compose.ui.graphics.Color(0xFF6750A4)
        assertEquals(variant, lyricSubColor(true, line, variant, isActive = true))
        assertEquals(variant, lyricSubColor(true, line, variant, isActive = false))
        assertEquals(0.95f, lyricSubColor(false, line, variant, isActive = true).alpha, 0.01f)
        assertEquals(0.85f, lyricSubColor(false, line, variant, isActive = false).alpha, 0.01f)
        // The colour the solver guarantees is the one drawn: secondary reaches 4.5:1 over the veil on the worst cover.
        val covers = listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF0000FF.toInt())
        for (th in AllThemes) {
            val r = CoverScrimMath.regions(covers, covers, th.surface, th.onSurface, th.onSurfaceVariant)
            for (cover in covers) assertTrue(th.name, CoverScrimMath.contrastOver(r.secondary, th.surface, r.bottomPeak, cover) >= 4.5)
        }
    }

    @Test
    fun fullViewBarBandsAreTheTopAndBottomEdges() {
        val (top, bottom) = CoverBands.fullViewBarBands(800f)
        assertEquals(0f, top.top, 0f)
        assertEquals(CoverBands.HEADER_DP / 800f, top.bottom, 0.0001f)
        assertEquals(1f, bottom.bottom, 0f)
        assertEquals(1f - CoverBands.NAV_BAND_DP / 800f, bottom.top, 0.0001f)
        // A tiny height is clamped, never past the middle.
        val (t2, b2) = CoverBands.fullViewBarBands(10f)
        assertTrue(t2.bottom <= 0.45f && b2.top >= 0.55f)
    }

    private val toneDark = 0xFF1A1A2E.toInt()

    private fun veilFor(t: TestTheme, plan: CoverBands.PanelPlan) =
        CoverScrimMath.regions(plan.covers, plan.covers, t.surface, t.onSurface, t.onSurfaceVariant)

    @Test
    fun splitTonePanelCountsTheToneFieldAndTheCoverInItsTopBox() {
        val white = 0xFFFFFFFF.toInt()
        val g = grid(2, 2, white, white, white, white)
        val plan = CoverBands.panelPlan(CoverMode.SplitTone, g, 400f, 800f, DarkTheme.surface, toneDark)
        assertTrue(plan.covers.contains(toneDark))
        assertTrue(plan.covers.contains(white))
        // The bottom bar band is under the tone field, the status bar band over the cover.
        assertEquals(listOf(toneDark), plan.navCovers)
        assertEquals(listOf(white), plan.statusCovers)
        for (t in AllThemes) {
            val r = veilFor(t, plan)
            for (c in plan.covers) assertTrue("${t.name} ${c.toUInt().toString(16)}", CoverScrimMath.contrastOver(t.onSurface, t.surface, r.bottomPeak, c) >= 4.5)
        }
    }

    @Test
    fun polaroidAndCinemaAndMagazinePanelsCountTheSurfaceToo() {
        val g = grid(2, 2, 0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF808080.toInt(), 0xFFFF0000.toInt())
        for (mode in listOf(CoverMode.Polaroid, CoverMode.Cinema, CoverMode.Magazine)) for (t in AllThemes) {
            val plan = CoverBands.panelPlan(mode, g, 400f, 800f, t.surface, null)
            assertTrue(mode.name, plan.covers.contains(t.surface or 0xFF000000.toInt()))
            val r = veilFor(t, plan)
            assertTrue("${mode.name} ${t.name}", r.reached)
            for (c in plan.covers) assertTrue("${mode.name} ${t.name}", CoverScrimMath.contrastOver(t.onSurface, t.surface, r.bottomPeak, c) >= 4.5)
        }
        // Cinema: the bottom bar sits under the surface-coloured part.
        val cinema = CoverBands.panelPlan(CoverMode.Cinema, g, 400f, 800f, LightTheme.surface, null)
        assertEquals(listOf(LightTheme.surface or 0xFF000000.toInt()), cinema.navCovers)
    }

    @Test
    fun posterAndSpotlightPanelsHaveOnlyCoverColours() {
        val g = grid(2, 1, 0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        for (mode in listOf(CoverMode.Poster, CoverMode.Spotlight)) {
            assertEquals(setOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), CoverBands.panelPlan(mode, g, 400f, 400f, DarkTheme.surface, null).covers.toSet())
        }
        assertEquals(CoverBands.UNKNOWN_COVERS.toSet(), CoverBands.panelPlan(CoverMode.Poster, null, 400f, 800f, DarkTheme.surface, null).covers.toSet())
    }

    @Test
    fun aFullViewScrimReachesAaOnBrightDarkAndMixedCoversInEveryTheme() {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val grids = listOf(
            "bright" to grid(2, 2, white, white, white, white),
            "dark" to grid(2, 2, black, black, black, black),
            "mixed" to grid(2, 2, black, white, 0xFF808080.toInt(), 0xFFE53935.toInt()),
            "one bright cell" to grid(3, 3, *IntArray(9) { if (it == 4) white else black }),
        )
        for (t in AllThemes) for ((name, g) in grids) {
            val covers = CoverBands.fullViewCovers(g, 0.5f)
            val r = CoverScrimMath.regions(covers, covers, t.surface, t.onSurface, t.onSurfaceVariant)
            assertTrue("$name ${t.name} reached", r.reached)
            assertEquals(r.topPeak, r.bottomPeak, 0f)
            for (cover in covers) {
                assertTrue("$name ${t.name} onSurface", CoverScrimMath.contrastOver(t.onSurface, t.surface, r.bottomPeak, cover) >= 4.5)
                assertTrue("$name ${t.name} secondary", CoverScrimMath.contrastOver(r.secondary, t.surface, r.bottomPeak, cover) >= 4.5)
            }
        }
    }

    @Test
    fun aMissingGridMeansBothExtremes() {
        assertEquals(CoverBands.UNKNOWN_COVERS, CoverBands.bandCovers(null, 0.5f, FractionRect.FULL))
    }

    @Test
    fun cellsCoverAtLeastOneCellEvenForAThinBand() {
        val cells = CoverBands.cellColors(halves(), FractionRect(0.6f, 0f, 0.6f, 1f))
        assertEquals(1, cells.size)
    }

    @Test
    fun extremesSetAsideAtMostOneCellAtEachEnd() {
        // 100 mid greys and one white pixel: the single outlier is not a reason for a scrim.
        val grey = 0xFF808080.toInt()
        val withOutlier = IntArray(101) { if (it == 100) 0xFFFFFFFF.toInt() else grey }
        assertEquals(listOf(grey), CoverBands.extremes(withOutlier))
        // A small logo (two cells) under the title counts: text must stay readable wherever it lands.
        val logo = IntArray(100) { if (it < 2) 0xFFFFFFFF.toInt() else grey }
        assertEquals(listOf(grey, 0xFFFFFFFF.toInt()), CoverBands.extremes(logo))
        // Very few cells: nothing is set aside.
        assertEquals(listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), CoverBands.extremes(intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt())))
        assertEquals(CoverBands.UNKNOWN_COVERS, CoverBands.extremes(IntArray(0)))
    }

    @Test
    fun theTextBandIsMirroredInRightToLeftLandscape() {
        val ltr = CoverBands.plan(CoverMode.Poster, true, 800f, 360f, null, 0.5f, null, rtl = false)
        assertEquals(0.5f, ltr.text.left, eps)
        assertEquals(1f, ltr.text.right, eps)
        val rtl = CoverBands.plan(CoverMode.Poster, true, 800f, 360f, null, 0.5f, null, rtl = true)
        assertEquals(0f, rtl.text.left, eps)
        assertEquals(0.5f, rtl.text.right, eps)
        // Not measured yet: the default column, on the matching side.
        assertEquals(1f - CoverBands.DEFAULT_TEXT_LEFT, CoverBands.plan(CoverMode.Poster, true, 800f, 360f, null, null, null, rtl = true).text.right, eps)
        // The mirrored band reads the other side of the cover.
        val grid = de.yurtemre.sonora.ui.components.backdrop.CoverGrid(
            4, 1, intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt()), 800f / 360f,
        )
        assertEquals(listOf(0xFF000000.toInt()), CoverBands.bandCovers(grid, ltr.viewAspect, ltr.text))
        assertEquals(listOf(0xFFFFFFFF.toInt()), CoverBands.bandCovers(grid, rtl.viewAspect, rtl.text))
    }

    @Test
    fun edgesAreQuantizedSoTheBandOnlyGrows() {
        assertEquals(0.5f, CoverBands.quantizeEdge(0.5f, rtl = false)!!, 1e-4f)
        assertEquals(0.48f, CoverBands.quantizeEdge(0.4999f, rtl = false)!!, eps)
        // RTL: the band is [0, edge], so the edge is rounded up.
        assertEquals(0.52f, CoverBands.quantizeEdge(0.5001f, rtl = true)!!, 1e-4f)
        assertEquals(null, CoverBands.quantizeEdge(null, rtl = true))
    }

    @Test
    fun anAnimatedSurfaceReplacesOnlyTheDrawnColours() {
        val a = androidx.compose.ui.graphics.Color(0xFF111111)
        val b = androidx.compose.ui.graphics.Color(0xFF222222)
        val s = CoverScrims(a, a, a, a, listOf(1), 0.5f, 0.6f, 0.1f, 0.5f, false, true, false)
        val t = s.withSurface(b)
        assertEquals(b, t.scrim)
        assertEquals(b, t.backdrop)
        assertEquals(0.6f, t.bottomPeak, 0f)
        assertEquals(listOf(1), t.controlsUnder)
        // A Split tone field is not the surface and stays.
        val tone = androidx.compose.ui.graphics.Color(0xFF334455)
        assertEquals(tone, CoverScrims(a, tone, a, a, emptyList(), 0.5f, 0.6f, 0.1f, 0.5f, false, true, false).withSurface(b).backdrop)
    }

    @Test
    fun planUsesTheMeasuredTitleAndTheLayersShape() {
        val p = CoverBands.plan(CoverMode.Poster, false, 360f, 800f, 0.6f, null, null)
        assertEquals(0.6f, p.text.top, eps)
        assertEquals(1f, p.text.bottom, eps)
        assertEquals(360f / 800f, p.viewAspect, eps)
        // Not measured yet: a safe default, never nothing.
        assertEquals(CoverBands.DEFAULT_TITLE_TOP, CoverBands.plan(CoverMode.Spotlight, false, 360f, 800f, null, null, null).text.top, eps)
        // Landscape: the text column is on the end side.
        val land = CoverBands.plan(CoverMode.Poster, true, 800f, 360f, null, 0.5f, null)
        assertEquals(0.5f, land.text.left, eps)
        assertEquals(1f, land.text.right, eps)
        // Cinema crops the cover to its upper 62%, so its bands are in fractions of that.
        val cinema = CoverBands.plan(CoverMode.Cinema, false, 360f, 800f, 0.5f, null, null)
        assertEquals(360f / (800f * CoverBands.CINEMA_COVER), cinema.viewAspect, eps)
        assertEquals(0.5f / CoverBands.CINEMA_COVER, cinema.text.top, eps)
        // Magazine's header band reaches down to the end of its headline.
        assertEquals(0.3f, CoverBands.plan(CoverMode.Magazine, false, 360f, 800f, null, null, 0.3f).header.bottom, eps)
    }

    @Test
    fun measuredPositionsAreQuantizedDownSoTheBandOnlyGrows() {
        assertEquals(0.58f, CoverBands.quantizeDown(0.5999f)!!, eps)
        assertEquals(0.6f, CoverBands.quantizeDown(0.6f)!!, 1e-4f)
        assertEquals(null, CoverBands.quantizeDown(null))
    }

    @Test
    fun scrimProfilesHoldWhereTheTextSitsAndNeverGoBackwards() {
        val end = endScrimProfile(0.8f, 0.55f, 0.2f)
        assertEquals(0f, end.first().second, 0f)
        assertTrue(end.zipWithNext().all { (a, b) -> b.first >= a.first })
        // At and after the text start the alpha is the solved one.
        assertTrue(end.filter { it.first >= 0.55f }.all { it.second == 0.8f })
        val start = startScrimProfile(0.7f, 0.12f, 0.1f)
        assertTrue(start.zipWithNext().all { (a, b) -> b.first >= a.first })
        assertTrue(start.filter { it.first <= 0.12f }.all { it.second == 0.7f })
        assertEquals(0f, start.last().second, 0f)
        val cinema = cinemaScrimProfile(0.7f, 0.15f, 0.8f, 0.6f, 0.2f)
        assertTrue(cinema.zipWithNext().all { (a, b) -> b.first >= a.first })
        assertEquals(1f, cinema.last().second, 0f)
        assertTrue(cinema.filter { it.first in 0.6f..1f }.all { it.second >= 0.8f })
    }

    @Test
    fun theGridAveragesCellsAndKeepsTheAspect() {
        val px = IntArray(8 * 4) { if (it % 8 < 4) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val g = de.yurtemre.sonora.ui.components.backdrop.CoverGrid.from(px, 8, 4)!!
        assertEquals(2f, g.aspect, 0f)
        assertEquals(8, g.cols)
        assertEquals(0xFF000000.toInt(), g.argb[0])
        assertEquals(0xFFFFFFFF.toInt(), g.argb[7])
        assertEquals(null, de.yurtemre.sonora.ui.components.backdrop.CoverGrid.from(IntArray(0), 0, 0))
    }
}

class SplitToneThemeTest {
    @Test
    fun textIsTheThemeOnSurfaceAndAlwaysMeetsAaInEveryTheme() {
        for (t in AllThemes) for (c in Covers) {
            val colors = SplitToneMath.colors(CornerPalette(c, c, c, c), null, t.surface, t.onSurface, t.onSurfaceVariant)
            assertEquals(t.onSurface, colors.onTone)
            assertTrue("${t.name} ${c.toUInt().toString(16)}", SplitToneMath.contrast(colors.onTone, colors.tone) >= 4.5)
            assertTrue(SplitToneMath.contrast(colors.onToneVariant, colors.tone) >= 4.5)
        }
    }

    @Test
    fun toneIsPushedTowardsTheThemeSurface() {
        val dark = 0xFF303060.toInt()
        val bright = 0xFFE0E0A0.toInt()
        val lightOnDarkCover = SplitToneMath.colors(CornerPalette(dark, dark, dark, dark), null, LightTheme.surface, LightTheme.onSurface, LightTheme.onSurfaceVariant)
        assertTrue(SplitToneMath.luminance(lightOnDarkCover.tone) > SplitToneMath.luminance(dark))
        val darkOnBrightCover = SplitToneMath.colors(CornerPalette(bright, bright, bright, bright), null, DarkTheme.surface, DarkTheme.onSurface, DarkTheme.onSurfaceVariant)
        assertTrue(SplitToneMath.luminance(darkOnBrightCover.tone) < SplitToneMath.luminance(bright))
    }

    @Test
    fun lightThemeToneIsLightAndDarkThemeToneIsDark() {
        val mid = 0xFF8844AA.toInt()
        val p = CornerPalette(mid, mid, mid, mid)
        val light = SplitToneMath.colors(p, null, LightTheme.surface, LightTheme.onSurface, LightTheme.onSurfaceVariant)
        val dark = SplitToneMath.colors(p, null, DarkTheme.surface, DarkTheme.onSurface, DarkTheme.onSurfaceVariant)
        assertTrue(SplitToneMath.luminance(light.tone) > 0.3)
        assertTrue(SplitToneMath.luminance(dark.tone) < 0.1)
    }

    @Test
    fun amoledToneBlendsToTrueBlack() {
        val mid = 0xFF8844AA.toInt()
        val amoled = SplitToneMath.colors(CornerPalette(mid, mid, mid, mid), null, AmoledTheme.surface, AmoledTheme.onSurface, AmoledTheme.onSurfaceVariant)
        val dark = SplitToneMath.colors(CornerPalette(mid, mid, mid, mid), null, DarkTheme.surface, DarkTheme.onSurface, DarkTheme.onSurfaceVariant)
        assertTrue(SplitToneMath.luminance(amoled.tone) < SplitToneMath.luminance(dark.tone))
        assertTrue(SplitToneMath.luminance(amoled.tone) < 0.04)
    }

    @Test
    fun aThemeWhoseTextDoesNotReadOnItsSurfaceIsStillAdjusted() {
        val c = SplitToneMath.colors(null, 0xFF808080.toInt(), 0xFF808080.toInt(), 0xFF777777.toInt(), 0xFF777777.toInt())
        assertTrue(SplitToneMath.contrast(c.onTone, c.tone) >= 4.5)
    }

    @Test
    fun withoutPaletteOrSeedTheToneIsTheSurface() {
        val c = SplitToneMath.colors(null, null, DarkTheme.surface, DarkTheme.onSurface, DarkTheme.onSurfaceVariant)
        assertEquals(DarkTheme.surface, c.tone)
        val seeded = SplitToneMath.colors(null, 0xFF3366CC.toInt(), DarkTheme.surface, DarkTheme.onSurface, DarkTheme.onSurfaceVariant)
        assertTrue(seeded.tone != c.tone)
    }

    @Test
    fun splitToneFadeIsOpaqueBeforeTheCoverEnds() {
        val stops = splitToneFadeStops(androidx.compose.ui.graphics.Color.Black)
        assertEquals(0f, stops.first().second.alpha, 0f)
        assertEquals(1f, stops.last().second.alpha, 0f)
        assertTrue(stops.last().first < 0.74f)
        assertTrue(stops.toList().zipWithNext().all { (a, b) -> b.first > a.first && b.second.alpha >= a.second.alpha })
    }
}

class CoverSchemeMathTest {
    private val primary = 0xFF3F51B5.toInt()
    private val onPrimary = 0xFFFFFFFF.toInt()
    private val inverse = 0xFFBAC3FF.toInt()

    private fun colors(t: TestTheme, variant: Int = t.onSurfaceVariant) =
        CoverSchemeMath.colors(t.onSurface, variant, listOf(t.surface), primary, onPrimary, inverse)

    @Test
    fun contentIsTheThemesOwnTextInEveryTheme() {
        for (t in AllThemes) {
            val c = colors(t)
            assertEquals(t.onSurface, c.onSurface)
            assertEquals(t.onSurfaceVariant, c.onSurfaceVariant)
        }
    }

    @Test
    fun containersAreTranslucentGlassInLightAndDark() {
        for (t in AllThemes) {
            val c = colors(t)
            listOf(c.surfaceContainerLowest, c.surfaceContainer, c.surfaceContainerHighest, c.surfaceVariant).forEach { g ->
                assertTrue((g ushr 24) in 1..0x50)
                assertEquals(t.onSurface and 0xFFFFFF, g and 0xFFFFFF)
            }
        }
    }

    @Test
    fun contentStaysReadableOnGlassOverTheScrim() {
        for (t in AllThemes) {
            val c = colors(t)
            listOf(c.surfaceContainerLowest, c.surfaceContainer, c.surfaceContainerHighest).forEach { g ->
                assertTrue(t.name, SplitToneMath.contrast(c.onSurface, CoverSchemeMath.over(g, t.surface)) >= 4.5)
            }
        }
    }

    @Test
    fun accentIsThePrimaryWhileItContrastsWithTheScrim() {
        val light = colors(LightTheme)
        assertEquals(primary, light.primary)
        assertTrue(SplitToneMath.contrast(light.onPrimary, light.primary) >= 4.5)
    }

    @Test
    fun accentFallsBackToInversePrimaryOnADarkScrim() {
        val c = colors(DarkTheme)
        assertEquals(inverse, c.primary)
        assertTrue(SplitToneMath.contrast(c.onPrimary, c.primary) >= 4.5)
    }

    @Test
    fun accentAlwaysCarriesReadableContentAndIsAtLeastAsGoodAsThePrimary() {
        for (t in AllThemes) {
            val c = colors(t)
            assertTrue(SplitToneMath.contrast(c.onPrimary, c.primary) >= 4.5)
            assertTrue(SplitToneMath.contrast(c.primary, t.surface) >= minOf(CoverSchemeMath.ACCENT_CONTRAST, SplitToneMath.contrast(primary, t.surface)))
        }
    }

    @Test
    fun accentReachesThreeToOneOnEveryColourThatCanBeUnderTheControls() {
        val rnd = java.util.Random(42)
        val accents = listOf(
            Triple(0xFF3F51B5.toInt(), 0xFFFFFFFF.toInt(), 0xFFBAC3FF.toInt()),
            Triple(0xFF6750A4.toInt(), 0xFFFFFFFF.toInt(), 0xFFD0BCFF.toInt()),
            // A pale primary that fails on a light scrim and whose inverse is dark: forces the content-colour fallback.
            Triple(0xFFF2F2F2.toInt(), 0xFF202020.toInt(), 0xFF303030.toInt()),
        )
        repeat(300) {
            val cover = 0xFF000000.toInt() or rnd.nextInt(0x1000000)
            val cover2 = 0xFF000000.toInt() or rnd.nextInt(0x1000000)
            for (t in AllThemes) for ((p, on, ip) in accents) {
                val covers = CoverBands.extremes(intArrayOf(cover, cover2))
                val r = CoverScrimMath.regions(covers, covers, t.surface, t.onSurface, t.onSurfaceVariant)
                val unders = covers.map { CoverSchemeMath.over(CoverSchemeMath.withAlpha(t.surface, r.bottomPeak), it) }
                val c = CoverSchemeMath.colors(t.onSurface, r.secondary, unders, p, on, ip)
                for (u in unders) {
                    assertTrue("${t.name} ${cover.toUInt().toString(16)}", SplitToneMath.contrast(c.primary, u) >= CoverSchemeMath.ACCENT_CONTRAST)
                }
                assertTrue(SplitToneMath.contrast(c.onPrimary, c.primary) >= 4.5)
            }
        }
    }

    @Test
    fun anAccentThatFailsEverywhereFallsBackToTheContentColour() {
        // Neither the primary nor its inverse reaches 3:1 on a mid grey scrim.
        val grey = 0xFF808080.toInt()
        val c = CoverSchemeMath.colors(0xFF000000.toInt(), 0xFF111111.toInt(), listOf(grey), 0xFF858585.toInt(), 0xFF000000.toInt(), 0xFF7A7A7A.toInt())
        assertEquals(0xFF000000.toInt(), c.primary)
        assertTrue(SplitToneMath.contrast(c.onPrimary, c.primary) >= 4.5)
    }

    @Test
    fun theAccentIsCheckedAgainstTheWorstUnderColour() {
        // Indigo reads on white and its inverse on a dark colour, but neither on both: the content colour is used.
        val c = CoverSchemeMath.colors(LightTheme.onSurface, LightTheme.onSurfaceVariant, listOf(0xFFFFFFFF.toInt(), 0xFF202040.toInt()), primary, onPrimary, inverse)
        assertEquals(LightTheme.onSurface, c.primary)
        assertEquals(primary, CoverSchemeMath.colors(LightTheme.onSurface, LightTheme.onSurfaceVariant, listOf(0xFFFFFFFF.toInt()), primary, onPrimary, inverse).primary)
        assertEquals(inverse, CoverSchemeMath.colors(LightTheme.onSurface, LightTheme.onSurfaceVariant, listOf(0xFF202040.toInt()), primary, onPrimary, inverse).primary)
    }
}

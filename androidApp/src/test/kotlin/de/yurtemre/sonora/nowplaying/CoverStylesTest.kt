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
        val bright = CornerPalette(0xFFF2F2F2.toInt(), 0xFFF2F2F2.toInt(), 0xFFF2F2F2.toInt(), 0xFFF2F2F2.toInt())
        val light = CoverScrimMath.regions(bright, null, LightTheme.surface, LightTheme.onSurface, LightTheme.onSurfaceVariant)
        assertTrue(CoverScrimMath.prefersDarkIcons(light.statusBackground))
        assertTrue(CoverScrimMath.prefersDarkIcons(light.navBackground))
        val dark = CoverScrimMath.regions(bright, null, DarkTheme.surface, DarkTheme.onSurface, DarkTheme.onSurfaceVariant)
        assertFalse(CoverScrimMath.prefersDarkIcons(dark.statusBackground))
        assertFalse(CoverScrimMath.prefersDarkIcons(dark.navBackground))
        for (r in listOf(light, dark)) assertTrue(r.topPeak in CoverScrimMath.MIN_ALPHA..CoverScrimMath.MAX_ALPHA && r.bottomPeak in CoverScrimMath.MIN_ALPHA..CoverScrimMath.MAX_ALPHA)
    }

    @Test
    fun unknownCoverStillGetsReadableScrims() {
        for (t in AllThemes) {
            val r = CoverScrimMath.regions(null, null, t.surface, t.onSurface, t.onSurfaceVariant)
            assertTrue(contrastAt(t, CoverScrimMath.UNKNOWN_COVER, CoverScrimMath.minScrimAlpha(CoverScrimMath.UNKNOWN_COVER, t.surface, t.onSurface)) >= 4.5)
            assertTrue(r.bottomPeak >= CoverScrimMath.MIN_ALPHA)
        }
    }

    @Test
    fun fadeShapeIsSmoothAndMonotonic() {
        val fade = CoverScrimMath.FADE
        assertEquals(1f, fade.first().second, 0f)
        assertEquals(0f, fade.last().second, 0f)
        assertTrue(fade.zipWithNext().all { (a, b) -> b.first > a.first && b.second <= a.second })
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
        CoverSchemeMath.colors(t.onSurface, variant, t.surface, primary, onPrimary, inverse)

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
}

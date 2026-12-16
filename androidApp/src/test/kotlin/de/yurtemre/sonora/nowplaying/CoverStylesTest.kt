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
    fun splitToneTextAlwaysMeetsAa() {
        val samples = listOf(0xFF000000, 0xFF202020, 0xFF808080, 0xFFB0B0B0, 0xFFFFFFFF, 0xFFE53935, 0xFFFFEB3B, 0xFF1E88E5, 0xFF43A047, 0xFFFF9800)
            .map { it.toInt() }
        for (c in samples) {
            val colors = SplitToneMath.colors(CornerPalette(c, c, c, c), null)
            assertTrue("contrast for ${c.toUInt().toString(16)}", SplitToneMath.contrast(colors.onTone, colors.tone) >= 4.5)
        }
    }

    @Test
    fun lightCoverGetsDarkTextAndDarkCoverLightText() {
        val white = 0xFFF5F5F5.toInt()
        val black = 0xFF101010.toInt()
        assertEquals(SplitToneMath.DARK_TEXT, SplitToneMath.colors(CornerPalette(white, white, white, white), null).onTone)
        assertEquals(SplitToneMath.LIGHT_TEXT, SplitToneMath.colors(CornerPalette(black, black, black, black), null).onTone)
    }

    @Test
    fun splitToneFallsBackToSeedThenDarkNeutral() {
        val seed = 0xFF3366CC.toInt()
        assertTrue(SplitToneMath.colors(null, seed).tone != SplitToneMath.colors(null, null).tone)
        assertEquals(SplitToneMath.LIGHT_TEXT, SplitToneMath.colors(null, null).onTone)
    }
}

class CoverSchemeMathTest {
    private val white = 0xFFFFFFFF.toInt()
    private val ink = SplitToneMath.DARK_TEXT
    private val primary = 0xFF3F51B5.toInt()
    private val inverse = 0xFFBAC3FF.toInt()

    @Test
    fun onSurfaceIsTheContentColour() {
        listOf(white, ink).forEach { assertEquals(it, CoverSchemeMath.colors(it, primary, inverse).onSurface) }
    }

    @Test
    fun containersAreTranslucentGlassAndSurfacesOpaque() {
        listOf(white, ink).forEach {
            val c = CoverSchemeMath.colors(it, primary, inverse)
            listOf(c.surfaceContainerLowest, c.surfaceContainer, c.surfaceContainerHighest, c.surfaceVariant).forEach { g ->
                assertTrue((g ushr 24) in 1..0x50)
            }
            listOf(c.surface, c.surfaceContainerLow, c.surfaceContainerHigh).forEach { s -> assertEquals(0xFF, s ushr 24) }
        }
    }

    @Test
    fun contentStaysReadableOnGlassOverBlackAndWhiteCovers() {
        val c = CoverSchemeMath.colors(white, primary, inverse)
        for (cover in listOf(0xFF000000.toInt(), 0xFF303030.toInt())) {
            listOf(c.surfaceContainer, c.surfaceContainerHighest).forEach { g ->
                assertTrue(SplitToneMath.contrast(c.onSurface, CoverSchemeMath.over(g, cover)) >= 4.5)
            }
        }
        val d = CoverSchemeMath.colors(ink, primary, inverse)
        for (cover in listOf(0xFFFFFFFF.toInt(), 0xFFD0D0D0.toInt())) {
            assertTrue(SplitToneMath.contrast(d.onSurface, CoverSchemeMath.over(d.surfaceContainer, cover)) >= 4.5)
        }
    }

    @Test
    fun accentContrastsWithTheCoverSideAndCarriesReadableContent() {
        val onDark = CoverSchemeMath.colors(white, primary, inverse)
        assertEquals(inverse, onDark.primary)
        assertTrue(SplitToneMath.contrast(onDark.onPrimary, onDark.primary) >= 4.5)
        val onLight = CoverSchemeMath.colors(ink, primary, inverse)
        assertEquals(primary, onLight.primary)
    }

    @Test
    fun splitToneStaysCloseToTheCoverEdge() {
        val base = 0xFF8844AA.toInt()
        val tone = SplitToneMath.colors(CornerPalette(base, base, base, base), null).tone
        listOf(16, 8, 0).forEach { assertTrue(((tone ushr it) and 0xFF) <= ((base ushr it) and 0xFF)) }
        assertTrue(SplitToneMath.luminance(tone) > SplitToneMath.luminance(base) * 0.4)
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

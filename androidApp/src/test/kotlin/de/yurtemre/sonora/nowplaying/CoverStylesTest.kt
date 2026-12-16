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

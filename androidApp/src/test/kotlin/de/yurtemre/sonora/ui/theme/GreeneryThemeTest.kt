package de.yurtemre.sonora.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GreeneryThemeTest {

    @Test
    fun greeneryLightPassesWcagAaContrast() {
        assertAllKeyPairsPass("GreeneryLight", GreeneryLightScheme)
    }

    @Test
    fun greeneryDarkPassesWcagAaContrast() {
        assertAllKeyPairsPass("GreeneryDark", GreeneryDarkScheme)
    }

    @Test
    fun greeneryAmoledUsesPureBlackAndPassesContrast() {
        val amoled = GreeneryDarkScheme.withGreeneryAmoledSurfaces()
        assertTrueAmoled("GreeneryAmoled", amoled)
        assertAllKeyPairsPass("GreeneryAmoled", amoled)
    }

    @Test
    fun sleeveAndNeutralAmoledUsePureBlackAndClearTintAndVariant() {
        val sleeveAmoled = SleeveDarkScheme.withSleeveAmoledSurfaces()
        assertTrueAmoled("SleeveAmoled", sleeveAmoled)
        assertAllKeyPairsPass("SleeveAmoled", sleeveAmoled)

        val neutralAmoled = SleeveDarkScheme.withAmoledSurfaces()
        assertTrueAmoled("NeutralAmoled", neutralAmoled)
        assertEquals(AmoledColors.Container, neutralAmoled.surfaceContainer)
        assertEquals(AmoledColors.SurfaceVariant, neutralAmoled.surfaceVariant)
        assertAllKeyPairsPass("NeutralAmoled", neutralAmoled)
    }

    @Test
    fun everyNamedThemePassesContrastInLightDarkAndPitchBlack() {
        val named = ThemeColorSourceUi.entries.mapNotNull { source -> source.named?.let { source.name to it } }
        assertEquals(7, named.size)
        for ((name, theme) in named) {
            assertAllKeyPairsPass("${name}Light", theme.light)
            assertAllKeyPairsPass("${name}Dark", theme.dark)
            val amoled = theme.dark.withAmoledSurfaces()
            assertTrueAmoled("${name}Amoled", amoled)
            assertAllKeyPairsPass("${name}Amoled", amoled)
            for (s in listOf(theme.light, theme.dark, amoled)) {
                for (card in listOf(s.surfaceContainerLow, s.surfaceContainer, s.surfaceContainerHigh)) {
                    assertTrue("$name text on a card", ContrastMath.ratio(s.onSurfaceVariant, card) >= ContrastMath.MIN_TEXT)
                }
                assertTrue("$name accent text", ContrastMath.ratio(s.primary, s.surfaceContainerLow) >= ContrastMath.MIN_TEXT)
            }
        }
    }

    private fun assertTrueAmoled(name: String, s: ColorScheme) {
        assertEquals("$name background", Color.Black, s.background)
        assertEquals("$name surface", Color.Black, s.surface)
        assertEquals("$name surfaceDim", Color.Black, s.surfaceDim)
        assertEquals("$name surfaceContainerLowest", Color.Black, s.surfaceContainerLowest)
        assertEquals("$name surfaceTint", Color.Transparent, s.surfaceTint)
        assertTrue(
            "$name surfaceVariant luminance should be near-black",
            ContrastMath.luminance(s.surfaceVariant) < 0.015,
        )
    }

    private fun assertAllKeyPairsPass(name: String, s: ColorScheme) {
        assertTrue("$name fails ContrastMath.passes", ContrastMath.passes(s))
        val pairs = listOf(
            "onPrimary/primary" to (s.onPrimary to s.primary),
            "onPrimaryContainer/primaryContainer" to (s.onPrimaryContainer to s.primaryContainer),
            "onSecondary/secondary" to (s.onSecondary to s.secondary),
            "onSecondaryContainer/secondaryContainer" to (s.onSecondaryContainer to s.secondaryContainer),
            "onTertiary/tertiary" to (s.onTertiary to s.tertiary),
            "onTertiaryContainer/tertiaryContainer" to (s.onTertiaryContainer to s.tertiaryContainer),
            "onBackground/background" to (s.onBackground to s.background),
            "onSurface/surface" to (s.onSurface to s.surface),
            "onSurfaceVariant/surface" to (s.onSurfaceVariant to s.surface),
            "onSurfaceVariant/surfaceVariant" to (s.onSurfaceVariant to s.surfaceVariant),
            "onError/error" to (s.onError to s.error),
        )
        for ((label, pair) in pairs) {
            val r = ContrastMath.ratio(pair.first, pair.second)
            assertTrue("$name $label contrast $r < ${ContrastMath.MIN_TEXT}", r >= ContrastMath.MIN_TEXT)
        }
    }
}

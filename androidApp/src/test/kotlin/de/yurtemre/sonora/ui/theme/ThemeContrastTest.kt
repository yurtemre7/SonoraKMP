package de.yurtemre.sonora.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {
    private val fills = listOf(
        SleeveColors.Cobalt, SleeveColors.Ink, SleeveColors.Moss, SleeveColors.Label, SleeveColors.Fog,
        Color.White, Color.Black, Color(0xFFFFEB3B), Color(0xFF9E9E9E), Color(0xFF7B5CD6), Color(0xFFE5677F),
    )

    @Test
    fun onColorForClearsTextContrastOnAnyFill() {
        for (fill in fills) {
            val on = ThemeContrast.onColorFor(fill)
            assertTrue("$fill / $on", ContrastMath.ratio(on, fill) >= ThemeContrast.MIN_TEXT)
        }
    }

    @Test
    fun onColorForPicksDarkOnLightAndLightOnDark() {
        assertEquals(ThemeContrast.DarkContent, ThemeContrast.onColorFor(Color(0xFFFFEB3B)))
        assertEquals(ThemeContrast.DarkContent, ThemeContrast.onColorFor(Color.White))
        assertEquals(ThemeContrast.LightContent, ThemeContrast.onColorFor(SleeveColors.Ink))
        assertEquals(ThemeContrast.LightContent, ThemeContrast.onColorFor(Color.Black))
    }

    @Test
    fun onColorForAllClearsIconContrastOnEverySlice() {
        val slices = listOf(Color(0xFFFFEB3B), Color(0xFFFFC107), Color(0xFFFF9800))
        val on = ThemeContrast.onColorForAll(slices)
        assertEquals(ThemeContrast.DarkContent, on)
        slices.forEach { assertTrue(ContrastMath.ratio(on, it) >= ThemeContrast.MIN_ICON) }
    }

    @Test
    fun veilKeepsThemeTextReadableOverAnyCover() {
        val schemes = mapOf(
            "SleeveLight" to SleeveLightScheme,
            "SleeveDark" to SleeveDarkScheme,
            "SleeveAmoled" to SleeveDarkScheme.withSleeveAmoledSurfaces(),
            "GreeneryLight" to GreeneryLightScheme,
            "GreeneryDark" to GreeneryDarkScheme,
            "GreeneryAmoled" to GreeneryDarkScheme.withGreeneryAmoledSurfaces(),
        )
        for ((name, cs) in schemes) {
            val texts = listOf(cs.onSurface, cs.onSurfaceVariant)
            val alpha = ThemeContrast.veilAlpha(cs.surface, texts)
            assertTrue("$name veil $alpha", alpha in 0.35f..0.95f)
            for (cover in listOf(Color.Black, Color.White, Color(0xFF808080), Color(0xFFFF0000))) {
                val bg = ThemeContrast.over(cs.surface, alpha, cover)
                texts.forEach { t -> assertTrue("$name $t on $cover", ContrastMath.ratio(t, bg) >= ThemeContrast.MIN_TEXT) }
            }
        }
    }

    @Test
    fun veilFollowsTheTheme() {
        // Light theme veils are light, dark theme veils are dark: the veil is the surface, never black.
        val light = ThemeContrast.over(SleeveLightScheme.surface, ThemeContrast.veilAlpha(SleeveLightScheme.surface, listOf(SleeveLightScheme.onSurface)), Color.Black)
        val dark = ThemeContrast.over(SleeveDarkScheme.surface, ThemeContrast.veilAlpha(SleeveDarkScheme.surface, listOf(SleeveDarkScheme.onSurface)), Color.White)
        assertTrue(ContrastMath.luminance(light) > ContrastMath.luminance(dark))
    }
}

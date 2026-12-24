package de.yurtemre.sonora.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import de.yurtemre.sonora.ui.screens.nowplaying.CoverScrimMath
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
    fun lyricsVeilKeepsThemeTextReadableOverAnyCover() {
        val schemes = mapOf(
            "SleeveLight" to SleeveLightScheme,
            "SleeveDark" to SleeveDarkScheme,
            "SleeveAmoled" to SleeveDarkScheme.withSleeveAmoledSurfaces(),
            "GreeneryLight" to GreeneryLightScheme,
            "GreeneryDark" to GreeneryDarkScheme,
            "GreeneryAmoled" to GreeneryDarkScheme.withGreeneryAmoledSurfaces(),
        ) + ThemeColorSourceUi.entries.mapNotNull { s -> s.named?.let { s.name to it } }.flatMap { (name, t) ->
            listOf("${name}Light" to t.light, "${name}Dark" to t.dark, "${name}Amoled" to t.dark.withAmoledSurfaces())
        }
        val worst = listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        for ((name, cs) in schemes) {
            val scrim = cs.surface.toArgb() or 0xFF000000.toInt()
            for (text in listOf(cs.onSurface, cs.onSurfaceVariant)) {
                val t = text.toArgb() or 0xFF000000.toInt()
                val alpha = CoverScrimMath.regionAlpha(worst, scrim, t)
                assertTrue("$name veil $alpha", alpha < CoverScrimMath.MAX_ALPHA)
                for (cover in worst + listOf(0xFF808080.toInt(), 0xFFFF0000.toInt())) {
                    assertTrue("$name on $cover", CoverScrimMath.contrastOver(t, scrim, alpha, cover) >= ThemeContrast.MIN_TEXT)
                }
            }
        }
    }
}

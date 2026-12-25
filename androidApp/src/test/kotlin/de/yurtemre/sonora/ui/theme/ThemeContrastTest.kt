package de.yurtemre.sonora.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.THEME_SPINES
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.spineColors
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.themeSpineColors
import de.yurtemre.sonora.ui.screens.nowplaying.CoverScrimMath
import de.yurtemre.sonora.ui.screens.nowplaying.lyricSubColor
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

    private val schemes: Map<String, ColorScheme> =
        mapOf(
            "SleeveLight" to SleeveLightScheme,
            "SleeveDark" to SleeveDarkScheme,
            "SleeveAmoled" to SleeveDarkScheme.withSleeveAmoledSurfaces(),
            "GreeneryLight" to GreeneryLightScheme,
            "GreeneryDark" to GreeneryDarkScheme,
            "GreeneryAmoled" to GreeneryDarkScheme.withGreeneryAmoledSurfaces(),
        ) + ThemeColorSourceUi.entries.mapNotNull { s -> s.named?.let { s.name to it } }.flatMap { (name, t) ->
            listOf("${name}Light" to t.light, "${name}Dark" to t.dark, "${name}Amoled" to t.dark.withAmoledSurfaces())
        }

    /** The records on Home take any colour a cover has. */
    @Test
    fun aRecordsNameIsReadableAndTheRecordStandsOutInEveryTheme() {
        val seeds = (0..0xFFFFFF step 0x0B0D11).map { Color(0xFF000000 or it.toLong()) } + fills
        for ((name, cs) in schemes) {
            for (seed in seeds) {
                val c = spineColors(seed, cs)
                assertTrue("$name $seed", ContrastMath.ratio(c.ink, c.fill) >= ThemeContrast.MIN_TEXT)
                assertTrue("$name $seed on the surface", ContrastMath.ratio(c.fill, cs.surface) >= 1.2)
            }
            repeat(THEME_SPINES) { i ->
                val c = themeSpineColors(i, cs)
                assertTrue("$name theme $i", ContrastMath.ratio(c.ink, c.fill) >= ThemeContrast.MIN_TEXT)
            }
        }
    }

    /** App review U-26. */
    @Test
    fun aTranslationUnderALyricsLineStaysReadableInEveryTheme() {
        for ((name, cs) in schemes) for (active in listOf(true, false)) {
            val line = if (active) cs.primary else cs.onSurfaceVariant
            val shown = lyricSubColor(onCover = false, line, cs.onSurfaceVariant, active).compositeOver(cs.background)
            val ratio = ContrastMath.ratio(shown, cs.background)
            assertTrue("$name active=$active: $ratio", ratio >= ThemeContrast.MIN_TEXT)
        }
    }

    @Test
    fun lyricsVeilKeepsThemeTextReadableOverAnyCover() {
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

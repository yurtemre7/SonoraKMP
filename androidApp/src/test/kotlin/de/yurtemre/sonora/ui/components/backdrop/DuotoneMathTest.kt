package de.yurtemre.sonora.ui.components.backdrop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import de.yurtemre.sonora.shared.model.CornerColors
import de.yurtemre.sonora.shared.model.CornerPalette
import de.yurtemre.sonora.ui.screens.nowplaying.CoverScrimMath
import de.yurtemre.sonora.ui.theme.SleeveDarkScheme
import de.yurtemre.sonora.ui.theme.SleeveLightScheme
import de.yurtemre.sonora.ui.theme.ThemeContrast
import org.junit.Assert.assertTrue
import org.junit.Test

class DuotoneMathTest {
    private val palettes = listOf(
        CornerPalette(0xFF2A9D8F.toInt(), 0xFF7B5CD6.toInt(), 0xFFF2B24B.toInt(), 0xFFE5677F.toInt()),
        CornerPalette(0xFF000000.toInt(), 0xFF050505.toInt(), 0xFF101010.toInt(), 0xFF000000.toInt()),
        CornerPalette(0xFFFFFFFF.toInt(), 0xFFF8F8F8.toInt(), 0xFFFFFFFF.toInt(), 0xFFEEEEEE.toInt()),
        CornerPalette(0xFFFFEB3B.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF1B1B20.toInt()),
    )

    @Test
    fun lightThemeDuotoneIsLighterThanDarkThemeDuotone() {
        for (p in palettes) {
            val (ls, lh) = DuotoneMath.endpoints(p, dark = false)
            val (ds, dh) = DuotoneMath.endpoints(p, dark = true)
            assertTrue(ls.luminance() >= ds.luminance())
            assertTrue(lh.luminance() >= dh.luminance())
        }
    }

    @Test
    fun duotoneNeverLeavesTheCornerRangeOnTheTextSide() {
        // Light theme text is dark: shadows may not get darker than the darkest corner. Dark theme text is light:
        // highlights may not get brighter than the brightest corner. That keeps the corner-solved scrim valid.
        for (p in palettes) {
            val corners = listOf(p.topStart, p.topEnd, p.bottomStart, p.bottomEnd).map { Color(it or 0xFF000000.toInt()) }
            val (ls, _) = DuotoneMath.endpoints(p, dark = false)
            val (_, dh) = DuotoneMath.endpoints(p, dark = true)
            assertTrue(ls.luminance() >= corners.minOf { it.luminance() } - 1e-4f)
            assertTrue(dh.luminance() <= corners.maxOf { it.luminance() } + 1e-4f)
        }
    }

    @Test
    fun scrimmedDuotoneKeepsTextReadableInLightAndDark() {
        for ((dark, cs) in listOf(false to SleeveLightScheme, true to SleeveDarkScheme)) {
            for (p in palettes) {
                val scrim = maxOf(0.7f, CornerColors.scrimAlpha(p, cs.surface.toArgb(), cs.onSurface.toArgb()))
                val (shadow, highlight) = DuotoneMath.endpoints(p, dark)
                for (image in listOf(shadow, highlight)) {
                    val c = CoverScrimMath.contrastOver(cs.onSurface.toArgb() or 0xFF000000.toInt(), cs.surface.toArgb() or 0xFF000000.toInt(), scrim, image.toArgb())
                    assertTrue("dark=$dark $p $c", c >= ThemeContrast.MIN_TEXT)
                }
            }
        }
    }
}

package de.yurtemre.sonora.ui.theme

import androidx.compose.material3.ColorScheme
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
        assertEquals(GreeneryColors.AmoledBackground, amoled.background)
        assertEquals(GreeneryColors.AmoledBackground, amoled.surface)
        assertAllKeyPairsPass("GreeneryAmoled", amoled)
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

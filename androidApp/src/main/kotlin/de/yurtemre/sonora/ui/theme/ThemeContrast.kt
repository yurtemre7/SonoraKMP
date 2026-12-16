package de.yurtemre.sonora.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import de.yurtemre.sonora.ui.screens.nowplaying.SplitToneMath

/**
 * Content colours for fills the theme does not control (generated sleeves, seed swatches). Thin wrapper over
 * [SplitToneMath] (WCAG contrast, white or near-black) so there is one implementation. 4.5:1 for text, 3:1 for icons.
 */
object ThemeContrast {
    val LightContent = Color(SplitToneMath.LIGHT_TEXT)
    val DarkContent = Color(SplitToneMath.DARK_TEXT)

    const val MIN_TEXT = 4.5
    const val MIN_ICON = 3.0

    /** White or near-black, whichever has the higher contrast with [background]. */
    fun onColorFor(background: Color): Color = Color(SplitToneMath.onColorFor(background.toArgb()))

    /** The content colour whose worst contrast over all [backgrounds] is the highest (for icons over several slices). */
    fun onColorForAll(backgrounds: List<Color>): Color {
        if (backgrounds.isEmpty()) return LightContent
        fun worst(c: Color) = backgrounds.minOf { SplitToneMath.contrast(c.toArgb(), it.toArgb()) }
        return if (worst(LightContent) >= worst(DarkContent)) LightContent else DarkContent
    }
}

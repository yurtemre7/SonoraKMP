package de.yurtemre.sonora.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.roundToInt

/**
 * Pure contrast helpers for content drawn on colours the theme does not control (generated sleeves, seed swatches,
 * covers). WCAG 2.x: 4.5:1 for text, 3:1 for icons and UI parts.
 */
object ThemeContrast {
    /** Content colour on a dark generated fill. */
    val LightContent = Color.White

    /** Content colour on a light generated fill (the Sleeve near-black, not pure black). */
    val DarkContent = Color(0xFF111114)

    const val MIN_TEXT = 4.5
    const val MIN_ICON = 3.0

    /** White or near-black, whichever has the higher contrast with [background] (always >= 4.5:1 for opaque fills). */
    fun onColorFor(background: Color): Color =
        if (ContrastMath.ratio(LightContent, background) >= ContrastMath.ratio(DarkContent, background)) LightContent else DarkContent

    /** The content colour whose worst contrast over all [backgrounds] is the highest (for icons over several slices). */
    fun onColorForAll(backgrounds: List<Color>): Color {
        if (backgrounds.isEmpty()) return LightContent
        fun worst(c: Color) = backgrounds.minOf { ContrastMath.ratio(c, it) }
        return if (worst(LightContent) >= worst(DarkContent)) LightContent else DarkContent
    }

    /** [fg] drawn at [alpha] over the opaque [bg] (sRGB blend, as the GPU does it); opaque result. */
    fun over(fg: Color, alpha: Float, bg: Color): Color = Color(
        red = fg.red * alpha + bg.red * (1f - alpha),
        green = fg.green * alpha + bg.green * (1f - alpha),
        blue = fg.blue * alpha + bg.blue * (1f - alpha),
    )

    /**
     * Smallest opacity (0.35..0.95) of a [surface] veil laid over any cover that keeps every colour in [texts] at
     * [minContrast]:1. The cover is unknown, so the worst case is assumed: pure black and pure white, whichever
     * gets closer to the text. Light theme -> dark text -> black cover is the worst case, and the other way round.
     */
    fun veilAlpha(surface: Color, texts: List<Color>, minContrast: Double = MIN_TEXT): Float {
        val extremes = listOf(Color.Black, Color.White)
        for (step in 35..95) {
            val a = step / 100f
            val ok = texts.all { t -> extremes.all { c -> ContrastMath.ratio(t, over(surface, a, c)) >= minContrast } }
            if (ok) return a
        }
        return 0.95f
    }

    /** Same as [veilAlpha] but rounded to the percent, for tests and logs. */
    fun veilPercent(surface: Color, texts: List<Color>): Int = (veilAlpha(surface, texts) * 100).roundToInt()

}

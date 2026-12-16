package de.yurtemre.sonora.ui.screens.nowplaying

import de.yurtemre.sonora.shared.model.CornerPalette
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** The solid field of the Split tone style and the colour of the text on it (both opaque ARGB). */
internal data class SplitToneColors(val tone: Int, val onTone: Int)

/**
 * Pure colour maths for the Split tone style. The tone is the cover's bottom edge (average of the two bottom
 * corners, the part the fade starts from) lightly pulled towards black (just enough to give the text its contrast and to keep the join with the cover seamless); a cover with a very
 * light bottom edge keeps a light tone instead. The text is white or near-black, whichever has the higher WCAG
 * contrast on the tone, which is always at least 4.5:1 (the two contrasts cross at about 4.58:1).
 */
internal object SplitToneMath {
    const val LIGHT_TEXT = 0xFFFFFFFF.toInt()
    const val DARK_TEXT = 0xFF111114.toInt()
    private const val FALLBACK = 0xFF1B1B20.toInt()
    private const val DARKEN = 0.22f
    private const val LIGHT_COVER_LUMINANCE = 0.5

    fun colors(palette: CornerPalette?, seed: Int?): SplitToneColors {
        val base = when {
            palette != null -> mix(palette.bottomStart, palette.bottomEnd, 0.5f)
            seed != null -> seed
            else -> return SplitToneColors(FALLBACK, LIGHT_TEXT)
        } or ALPHA
        val tone = if (luminance(base) > LIGHT_COVER_LUMINANCE) mix(base, 0xFF000000.toInt(), 0.08f) else mix(base, 0xFF000000.toInt(), DARKEN)
        return SplitToneColors(tone or ALPHA, onColorFor(tone))
    }

    /** White or near-black text, whichever contrasts more with [background]. */
    fun onColorFor(background: Int): Int =
        if (contrast(LIGHT_TEXT, background) >= contrast(DARK_TEXT, background)) LIGHT_TEXT else DARK_TEXT

    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** WCAG relative luminance of an sRGB colour (alpha ignored). */
    fun luminance(argb: Int): Double {
        fun channel(shift: Int): Double {
            val v = ((argb ushr shift) and 0xFF) / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int): Int {
            val x = (a ushr shift) and 0xFF
            val y = (b ushr shift) and 0xFF
            return (x + (y - x) * t).roundToInt().coerceIn(0, 255)
        }
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private const val ALPHA = 0xFF000000.toInt()
}

package de.yurtemre.sonora.ui.screens.nowplaying

import de.yurtemre.sonora.shared.model.CornerPalette
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** The solid field of the Split tone style and the colours of the text on it (all opaque ARGB). */
internal data class SplitToneColors(val tone: Int, val onTone: Int, val onToneVariant: Int)

/**
 * Pure colour maths for the Split tone style, driven by the app theme. The tone starts from the cover's bottom edge
 * (average of the two bottom corners, where the fade starts) and is pushed towards the theme's [surface]: lighter and
 * softer in the light theme, darker in the dark one and nearly true black with AMOLED. The text is the theme's
 * onSurface; the tone is then moved further towards the surface (and, if the theme itself cannot give 4.5:1, towards
 * white or black) until that text reaches WCAG AA on it. The artist line uses onSurfaceVariant only while it passes too.
 */
internal object SplitToneMath {
    const val LIGHT_TEXT = 0xFFFFFFFF.toInt()
    const val DARK_TEXT = 0xFF111114.toInt()
    private const val BLACK = 0xFF000000.toInt()
    private const val MIN_CONTRAST = 4.5
    private const val PUSH_LIGHT = 0.55f
    private const val PUSH_DARK = 0.40f
    private const val PUSH_AMOLED = 0.72f
    private const val AMOLED_LUMINANCE = 0.005
    private const val STEP = 0.04f

    fun colors(palette: CornerPalette?, seed: Int?, surface: Int, onSurface: Int, onSurfaceVariant: Int): SplitToneColors {
        val surf = surface or ALPHA
        val text = onSurface or ALPHA
        val base = when {
            palette != null -> mix(palette.bottomStart or ALPHA, palette.bottomEnd or ALPHA, 0.5f)
            seed != null -> seed or ALPHA
            else -> surf
        }
        val lum = luminance(surf)
        val push = when {
            lum < AMOLED_LUMINANCE -> PUSH_AMOLED
            lum < 0.5 -> PUSH_DARK
            else -> PUSH_LIGHT
        }
        var tone = mix(base, surf, push)
        // Towards the surface first (the theme guarantees its own text reads on it) ...
        var t = push
        while (contrast(text, tone) < MIN_CONTRAST && t < 1f) {
            t = min(1f, t + STEP)
            tone = mix(base, surf, t)
        }
        // ... and, for a theme whose text does not read on its own surface, towards white or black.
        if (contrast(text, tone) < MIN_CONTRAST) {
            val extreme = if (contrast(text, LIGHT_TEXT) >= contrast(text, BLACK)) LIGHT_TEXT else BLACK
            var e = 0f
            while (contrast(text, tone) < MIN_CONTRAST && e < 1f) {
                e = min(1f, e + STEP)
                tone = mix(tone, extreme, e)
            }
        }
        val variant = (onSurfaceVariant or ALPHA).takeIf { contrast(it, tone) >= MIN_CONTRAST } ?: text
        return SplitToneColors(tone or ALPHA, text, variant)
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
        fun channel(shift: Int): Double = LINEAR[(argb ushr shift) and 0xFF]
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    internal fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int): Int {
            val x = (a ushr shift) and 0xFF
            val y = (b ushr shift) and 0xFF
            return (x + (y - x) * t).roundToInt().coerceIn(0, 255)
        }
        return ALPHA or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** The linear value of every 8-bit sRGB channel; the scrim solvers ask for it tens of thousands of times per cover. */
    private val LINEAR = DoubleArray(256) {
        val v = it / 255.0
        if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private const val ALPHA = 0xFF000000.toInt()
}

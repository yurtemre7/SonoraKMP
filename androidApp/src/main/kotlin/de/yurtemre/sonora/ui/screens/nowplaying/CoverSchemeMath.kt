package de.yurtemre.sonora.ui.screens.nowplaying

import kotlin.math.roundToInt

/** The colours [OnCoverTheme] overrides, as ARGB ints so the derivation is a pure, testable function. */
internal data class CoverSchemeColors(
    val onSurface: Int,
    val onSurfaceVariant: Int,
    /** Opaque surfaces (sheets and dialogs opened from the player keep a readable background). */
    val surface: Int,
    val surfaceContainerLow: Int,
    val surfaceContainerHigh: Int,
    /** Translucent glass: toggle buttons, the seek track and chips on top of the cover. */
    val surfaceContainerLowest: Int,
    val surfaceContainer: Int,
    val surfaceContainerHighest: Int,
    val surfaceVariant: Int,
    val outline: Int,
    val outlineVariant: Int,
    /** The accent for checked buttons, the play button and the seek bar, with the colour of what sits on it. */
    val primary: Int,
    val onPrimary: Int,
)

/**
 * Pure derivation of a coherent "on cover" colour scheme from the [content] colour (light over a dark cover, or the
 * dark text of a light Split tone field). Containers are the content colour at low alpha, so they read as glass over
 * any cover whatever the app theme; the accent is whichever of [primary] and [inversePrimary] contrasts more with the
 * side of the cover the content is not on.
 */
internal object CoverSchemeMath {
    private const val DARK_SURFACE = 0xFF1C1C21.toInt()
    private const val LIGHT_SURFACE = 0xFFF4F4F8.toInt()

    fun colors(content: Int, primary: Int, inversePrimary: Int): CoverSchemeColors {
        val opaque = content or ALPHA
        val lightContent = SplitToneMath.luminance(opaque) > 0.5
        val base = if (lightContent) DARK_SURFACE else LIGHT_SURFACE
        val backdrop = if (lightContent) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        val accent = listOf(primary or ALPHA, inversePrimary or ALPHA).maxBy { SplitToneMath.contrast(it, backdrop) }
        return CoverSchemeColors(
            onSurface = opaque,
            onSurfaceVariant = withAlpha(opaque, 0.78f),
            surface = base,
            surfaceContainerLow = base,
            surfaceContainerHigh = base,
            surfaceContainerLowest = withAlpha(opaque, 0.08f),
            surfaceContainer = withAlpha(opaque, 0.16f),
            surfaceContainerHighest = withAlpha(opaque, 0.26f),
            surfaceVariant = withAlpha(opaque, 0.20f),
            outline = withAlpha(opaque, 0.60f),
            outlineVariant = withAlpha(opaque, 0.30f),
            primary = accent,
            onPrimary = SplitToneMath.onColorFor(accent),
        )
    }

    /** [argb] with its alpha replaced by [alpha] (0..1). */
    fun withAlpha(argb: Int, alpha: Float): Int =
        ((alpha * 255f).roundToInt().coerceIn(0, 255) shl 24) or (argb and 0x00FFFFFF)

    /** [top] (any alpha) composited over the opaque [bottom]. */
    fun over(top: Int, bottom: Int): Int {
        val a = (top ushr 24) / 255.0
        fun ch(shift: Int): Int {
            val t = (top ushr shift) and 0xFF
            val b = (bottom ushr shift) and 0xFF
            return (t * a + b * (1 - a)).roundToInt().coerceIn(0, 255)
        }
        return ALPHA or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private const val ALPHA = 0xFF000000.toInt()
}

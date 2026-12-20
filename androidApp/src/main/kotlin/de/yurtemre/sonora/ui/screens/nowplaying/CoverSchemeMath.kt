package de.yurtemre.sonora.ui.screens.nowplaying

import kotlin.math.roundToInt

/**
 * The colours [OnCoverTheme] overrides on top of the app's own scheme, as ARGB ints so the derivation is a pure,
 * testable function. The opaque surfaces (sheets and dialogs opened from the player) are not here: they stay the
 * theme's real ones.
 */
internal data class CoverSchemeColors(
    val onSurface: Int,
    val onSurfaceVariant: Int,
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
 * Pure derivation of the "on cover" colours from the app theme. Content is the theme's onSurface (and
 * [onSurfaceVariant] where the scrim maths found it readable); containers are the content colour at low alpha, so they
 * read as glass over the scrim in the light and the dark theme alike. The accent is the theme's primary while it holds
 * [ACCENT_CONTRAST] against every colour that can really be under the controls ([unders]: the scrim composited over the
 * cover extremes behind them, the panel, or the Split tone field), else inversePrimary if that does, else the content
 * colour itself (which the scrim solver guarantees 4.5:1 on those colours).
 */
internal object CoverSchemeMath {
    /** Non-text contrast (WCAG 1.4.11) the accent needs against the colour under it. */
    const val ACCENT_CONTRAST = 3.0

    fun colors(
        onSurface: Int,
        onSurfaceVariant: Int,
        unders: List<Int>,
        primary: Int,
        onPrimary: Int,
        inversePrimary: Int,
    ): CoverSchemeColors {
        val content = onSurface or ALPHA
        val under = unders.ifEmpty { listOf(content) }.map { it or ALPHA }
        fun worst(c: Int) = under.minOf { SplitToneMath.contrast(c, it) }
        val p = primary or ALPHA
        val ip = inversePrimary or ALPHA
        val accent = when {
            worst(p) >= ACCENT_CONTRAST -> p
            worst(ip) >= ACCENT_CONTRAST -> ip
            else -> content
        }
        val on = (onPrimary or ALPHA).takeIf { accent == p && SplitToneMath.contrast(it, accent) >= 4.5 }
            ?: SplitToneMath.onColorFor(accent)
        return CoverSchemeColors(
            onSurface = content,
            onSurfaceVariant = onSurfaceVariant or ALPHA,
            surfaceContainerLowest = withAlpha(content, 0.08f),
            surfaceContainer = withAlpha(content, 0.16f),
            surfaceContainerHighest = withAlpha(content, 0.26f),
            surfaceVariant = withAlpha(content, 0.20f),
            outline = withAlpha(content, 0.60f),
            outlineVariant = withAlpha(content, 0.30f),
            primary = accent,
            onPrimary = on,
        )
    }

    /**
     * The colours under the controls in a panel view (D-119): the panel veil ([surface] at [veil]) over what the cover
     * layer paints where the controls stand ([layerUnder], the player solution's colours there, which already include
     * the layer's own text scrim). Every colour the layer shows anywhere ([allCovers]) is a far too pessimistic stand-in
     * (a dark patch at the top of the cover is not behind the play button) and is only used while [layerUnder] is unknown.
     */
    fun panelControlsUnder(layerUnder: List<Int>?, allCovers: List<Int>, surface: Int, veil: Float): List<Int> {
        val veilArgb = withAlpha(surface, veil)
        return (layerUnder?.takeIf { it.isNotEmpty() } ?: allCovers).map { over(veilArgb, it or ALPHA) }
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

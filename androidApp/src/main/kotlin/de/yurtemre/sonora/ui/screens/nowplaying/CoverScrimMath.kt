package de.yurtemre.sonora.ui.screens.nowplaying

import de.yurtemre.sonora.shared.model.CornerPalette

/** The scrim a region needs: its minimum [alpha] and the secondary text colour (ARGB) that stays readable on it. */
internal data class RegionScrim(val alpha: Float, val secondary: Int)

/**
 * Pure maths for the scrims of the cover-led styles. The scrim is the theme's surface colour (near-white in light,
 * dark in dark, black with AMOLED) and text is the theme's onSurface, so the cover fades into the app's own look. How
 * strong the scrim has to be depends on the cover: the solver finds the weakest alpha at which the text reaches
 * [MIN_CONTRAST] (WCAG AA) against the scrim composited over the cover colour behind the text.
 */
internal object CoverScrimMath {
    const val MIN_CONTRAST = 4.5
    const val MIN_ALPHA = 0.35f
    const val MAX_ALPHA = 0.97f
    private const val STEP = 0.01f

    /** A cover colour assumed when nothing is known about it (no palette, no seed): mid grey, hard for either text colour. */
    const val UNKNOWN_COVER = 0xFF808080.toInt()

    /**
     * The shape of every edge scrim as (distance from the solid edge 0..1, share of the peak alpha). Smooth and
     * multi-stop: it holds near the peak where the text sits and eases out to nothing over the cover.
     */
    val FADE: List<Pair<Float, Float>> = listOf(0f to 1f, 0.5f to 0.97f, 0.68f to 0.78f, 0.84f to 0.4f, 1f to 0f)

    /** The share of the peak the gradient still has where the text sits (the [FADE] stop at 0.68). */
    const val FADE_HOLD = 0.78f

    /** WCAG contrast of [text] against [scrim] at [alpha] composited over [cover]. */
    fun contrastOver(text: Int, scrim: Int, alpha: Float, cover: Int): Double =
        SplitToneMath.contrast(text, CoverSchemeMath.over(CoverSchemeMath.withAlpha(scrim, alpha), cover or OPAQUE))

    /** The weakest alpha in [MIN_ALPHA]..[MAX_ALPHA] at which [text] reaches [MIN_CONTRAST] over [cover]; [MAX_ALPHA] if none does. */
    fun minScrimAlpha(cover: Int, scrim: Int, text: Int): Float {
        var a = MIN_ALPHA
        while (a < MAX_ALPHA) {
            if (contrastOver(text, scrim, a, cover) >= MIN_CONTRAST) return a
            a += STEP
        }
        return MAX_ALPHA
    }

    /** The alpha that serves every one of [covers] (the region's sample colours): the strongest of their minimums. */
    fun regionAlpha(covers: List<Int>, scrim: Int, text: Int): Float = covers.maxOf { minScrimAlpha(it, scrim, text) }

    /**
     * The scrim for a region with title and artist text: the alpha for [onSurface], and the secondary colour, which is
     * [onSurfaceVariant] only while it reaches 4.5:1 on every cover colour at an alpha not much stronger than
     * [onSurface] needs, else [onSurface].
     */
    fun plan(covers: List<Int>, scrim: Int, onSurface: Int, onSurfaceVariant: Int): RegionScrim {
        val strong = regionAlpha(covers, scrim, onSurface)
        val soft = regionAlpha(covers, scrim, onSurfaceVariant)
        val softOk = soft <= strong + VARIANT_EXTRA_ALPHA &&
            covers.all { contrastOver(onSurfaceVariant, scrim, soft, it) >= MIN_CONTRAST }
        return if (softOk) RegionScrim(maxOf(strong, soft), onSurfaceVariant) else RegionScrim(strong, onSurface)
    }

    private const val VARIANT_EXTRA_ALPHA = 0.15f

    /** The peak alpha of an edge gradient whose [FADE_HOLD] share is [regionAlpha] (clamped). */
    fun peakFor(regionAlpha: Float): Float = (regionAlpha / FADE_HOLD).coerceIn(MIN_ALPHA, MAX_ALPHA)

    /** The two top or bottom corner colours of [palette], else the [seed], else [UNKNOWN_COVER]; all opaque. */
    fun coverSamples(palette: CornerPalette?, seed: Int?, top: Boolean): List<Int> = when {
        palette != null -> if (top) listOf(palette.topStart, palette.topEnd) else listOf(palette.bottomStart, palette.bottomEnd)
        seed != null -> listOf(seed)
        else -> listOf(UNKNOWN_COVER)
    }.map { it or OPAQUE }

    /** Average of [colors] (opaque). */
    fun average(colors: List<Int>): Int {
        fun ch(shift: Int) = colors.sumOf { (it ushr shift) and 0xFF } / colors.size
        return OPAQUE or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** The colour that ends up under a bar: [scrim] at [alpha] over the average of [covers]. */
    fun colorUnder(covers: List<Int>, scrim: Int, alpha: Float): Int =
        CoverSchemeMath.over(CoverSchemeMath.withAlpha(scrim, alpha), average(covers))

    /** System bar icons are dark when black contrasts with [background] at least as much as white does. */
    fun prefersDarkIcons(background: Int): Boolean =
        SplitToneMath.contrast(0xFF000000.toInt(), background) >= SplitToneMath.contrast(0xFFFFFFFF.toInt(), background)

    /** What [regions] works out for a cover: the edge scrims' peak alphas, the secondary text colour and the colours under the system bars. */
    data class Regions(val topPeak: Float, val bottomPeak: Float, val secondary: Int, val statusBackground: Int, val navBackground: Int)

    /**
     * The scrims for the header (top corners) and the title and controls (bottom corners) of a cover, with the colours
     * that end up under the status and navigation bar ([navShare] is the share of the bottom peak that reaches the edge).
     */
    fun regions(
        palette: CornerPalette?,
        seed: Int?,
        surface: Int,
        onSurface: Int,
        onSurfaceVariant: Int,
        navShare: Float = 1f,
    ): Regions {
        val scrim = surface or OPAQUE
        val topCovers = coverSamples(palette, seed, top = true)
        val bottomCovers = coverSamples(palette, seed, top = false)
        val topPeak = peakFor(regionAlpha(topCovers, scrim, onSurface or OPAQUE))
        val bottom = plan(bottomCovers, scrim, onSurface or OPAQUE, onSurfaceVariant or OPAQUE)
        val bottomPeak = peakFor(bottom.alpha)
        return Regions(
            topPeak, bottomPeak, bottom.secondary,
            statusBackground = colorUnder(topCovers, scrim, topPeak),
            navBackground = colorUnder(bottomCovers, scrim, bottomPeak * navShare),
        )
    }

    private const val OPAQUE = 0xFF000000.toInt()
}

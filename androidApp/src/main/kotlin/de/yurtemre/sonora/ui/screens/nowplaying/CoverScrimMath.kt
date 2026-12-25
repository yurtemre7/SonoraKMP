package de.yurtemre.sonora.ui.screens.nowplaying

/**
 * The scrim a region needs: its minimum [alpha] and the secondary text colour (ARGB) that stays readable on it.
 * [reached] is false when even the strongest scrim cannot give [CoverScrimMath.MIN_CONTRAST] (a theme whose text does
 * not read on its own surface); [alpha] is then the maximum.
 */
internal data class RegionScrim(val alpha: Float, val secondary: Int, val reached: Boolean = true)

/** The weakest alpha that reaches the target contrast, and whether it does reach it. */
internal data class AlphaSolution(val alpha: Float, val reached: Boolean)

/**
 * Pure maths for the scrims of the cover-led styles. The scrim is the theme's surface colour (near-white in light,
 * dark in dark, black with AMOLED) and text is the theme's onSurface, so the cover fades into the app's own look. How
 * strong the scrim has to be depends on the cover: the solver finds the weakest alpha at which the text reaches
 * [MIN_CONTRAST] (WCAG AA) against the scrim composited over each colour the band behind the text can have (the
 * luminance extremes from [CoverBands]), and the scrim then holds that alpha from where the text starts.
 */
internal object CoverScrimMath {
    const val MIN_CONTRAST = 4.5
    const val MIN_ALPHA = 0.35f
    const val MAX_ALPHA = 0.97f
    private const val STEP = 0.01f
    /** The alphas tried are MIN_ALPHA + i * STEP for i in 0 until STEPS (all below MAX_ALPHA). */
    private const val STEPS = 62

    /** A cover colour assumed when nothing is known about it: mid grey, hard for either text colour. */
    const val UNKNOWN_COVER = 0xFF808080.toInt()

    /** WCAG contrast of [text] against [scrim] at [alpha] composited over [cover]. */
    fun contrastOver(text: Int, scrim: Int, alpha: Float, cover: Int): Double =
        SplitToneMath.contrast(text, CoverSchemeMath.over(CoverSchemeMath.withAlpha(scrim, alpha), cover or OPAQUE))

    /** The weakest alpha in [MIN_ALPHA]..[MAX_ALPHA] at which [text] reaches [MIN_CONTRAST] over [cover], or [MAX_ALPHA] flagged as not reached. */
    fun solve(cover: Int, scrim: Int, text: Int): AlphaSolution {
        // Contrast only grows with the alpha (the scrim moves the colour towards the surface), so the first step that
        // reaches the target is found by bisection over the same 0.01 steps [solveLinear] walks: about 6 evaluations, not up to 62.
        var lo = 0
        var hi = STEPS
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (contrastOver(text, scrim, MIN_ALPHA + mid * STEP, cover) >= MIN_CONTRAST) hi = mid else lo = mid + 1
        }
        if (lo < STEPS) return AlphaSolution(MIN_ALPHA + lo * STEP, true)
        return AlphaSolution(MAX_ALPHA, contrastOver(text, scrim, MAX_ALPHA, cover) >= MIN_CONTRAST)
    }

    /** The reference for [solve]: the same search, one step at a time. */
    fun solveLinear(cover: Int, scrim: Int, text: Int): AlphaSolution {
        var a = MIN_ALPHA
        while (a < MAX_ALPHA) {
            if (contrastOver(text, scrim, a, cover) >= MIN_CONTRAST) return AlphaSolution(a, true)
            a += STEP
        }
        return AlphaSolution(MAX_ALPHA, contrastOver(text, scrim, MAX_ALPHA, cover) >= MIN_CONTRAST)
    }

    /** [solve]'s alpha. */
    fun minScrimAlpha(cover: Int, scrim: Int, text: Int): Float = solve(cover, scrim, text).alpha

    /** The solution that serves every one of [covers]: the strongest of their minimums, not reached if any is not. */
    fun regionSolution(covers: List<Int>, scrim: Int, text: Int): AlphaSolution {
        val all = covers.map { solve(it, scrim, text) }
        return AlphaSolution(all.maxOf { it.alpha }, all.all { it.reached })
    }

    /** The alpha that serves every one of [covers]. */
    fun regionAlpha(covers: List<Int>, scrim: Int, text: Int): Float = regionSolution(covers, scrim, text).alpha

    /**
     * The scrim for a region with title and artist text: the alpha for [onSurface], and the secondary colour, which is
     * [onSurfaceVariant] only while it reaches 4.5:1 on every cover colour at an alpha not much stronger than
     * [onSurface] needs, else [onSurface].
     */
    fun plan(covers: List<Int>, scrim: Int, onSurface: Int, onSurfaceVariant: Int): RegionScrim {
        val strong = regionSolution(covers, scrim, onSurface)
        val soft = regionSolution(covers, scrim, onSurfaceVariant)
        val softOk = soft.reached && soft.alpha <= strong.alpha + VARIANT_EXTRA_ALPHA &&
            covers.all { contrastOver(onSurfaceVariant, scrim, soft.alpha, it) >= MIN_CONTRAST }
        return if (softOk) RegionScrim(maxOf(strong.alpha, soft.alpha), onSurfaceVariant, strong.reached)
        else RegionScrim(strong.alpha, onSurface, strong.reached)
    }

    private const val VARIANT_EXTRA_ALPHA = 0.15f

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

    /**
     * What [regions] works out for a cover: the alpha the header scrim and the text scrim hold where the text sits
     * ([topPeak], [bottomPeak]), the secondary colour of the artist line under the text ([secondary]) and in the header
     * ([topSecondary]), the colours under the system bars, and whether every target was [reached].
     */
    data class Regions(
        val topPeak: Float,
        val bottomPeak: Float,
        val secondary: Int,
        val topSecondary: Int,
        val statusBackground: Int,
        val navBackground: Int,
        val reached: Boolean,
    )

    /**
     * The scrims for the header band ([topCovers]) and the title and controls band ([textCovers]), which are the
     * luminance extremes of the parts of the cover behind them, with the colours that end up under the status and
     * navigation bar ([navShare] is the share of the text scrim that reaches the bottom edge).
     */
    fun regions(
        topCovers: List<Int>,
        textCovers: List<Int>,
        surface: Int,
        onSurface: Int,
        onSurfaceVariant: Int,
        navShare: Float = 1f,
    ): Regions {
        val scrim = surface or OPAQUE
        val text = onSurface or OPAQUE
        val variant = onSurfaceVariant or OPAQUE
        val top = plan(topCovers, scrim, text, variant)
        val bottom = if (textCovers == topCovers) top else plan(textCovers, scrim, text, variant)
        val topAlpha = top.alpha.coerceIn(MIN_ALPHA, MAX_ALPHA)
        val bottomAlpha = bottom.alpha.coerceIn(MIN_ALPHA, MAX_ALPHA)
        return Regions(
            topAlpha, bottomAlpha, bottom.secondary, top.secondary,
            statusBackground = colorUnder(topCovers, scrim, topAlpha),
            navBackground = colorUnder(textCovers, scrim, bottomAlpha * navShare),
            reached = top.reached && bottom.reached,
        )
    }

    private const val OPAQUE = 0xFF000000.toInt()
}

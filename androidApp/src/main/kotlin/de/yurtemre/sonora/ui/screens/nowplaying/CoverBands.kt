package de.yurtemre.sonora.ui.screens.nowplaying

import de.yurtemre.sonora.ui.components.backdrop.CoverGrid
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/** A rectangle in fractions (0..1) of a view or of a source image. */
internal data class FractionRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    companion object {
        val FULL = FractionRect(0f, 0f, 1f, 1f)
    }
}

/**
 * Where the text sits, in fractions of the cover's view: the [header] band (status bar and top bar) and the [text]
 * band (title, artist and controls), plus the [viewAspect] (width / height) of the view the cover is cropped into.
 */
internal data class BandPlan(val viewAspect: Float, val header: FractionRect, val text: FractionRect)

/**
 * Pure maths that finds which part of a cover actually sits behind the text. A cover is drawn with
 * ContentScale.Crop (centred), so on a tall phone only its middle part is on screen: the old four-corner palette
 * measured pixels that were cropped away. Here a band of the screen is mapped back to the part of the source image it
 * shows, the cells of the [CoverGrid] under it are collected, and the darkest and the lightest of them (leaving out at most one cell at each end) are
 * the colours the scrim has to survive: extremes, not averages, so a bright patch under the text counts.
 */
internal object CoverBands {
    /** What nothing is known about the cover (loading, unreadable): both extremes, so the first scrim is strong, not weak. */
    val UNKNOWN_COVERS: List<Int> = listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt())

    /**
     * What the Split tone layer alone shows under the panel views' controls (D-119): the [tone] field, and the cover
     * cells of its fade band (from where the fade starts, [fadeStart] of the screen, to the cover's lower edge), which
     * show through above where the fade turns opaque on short screens. Counted unfaded, so it errs towards the fallback.
     */
    fun splitTonePanelLayerUnder(grid: CoverGrid?, widthDp: Float, heightDp: Float, tone: Int, fadeStart: Float): List<Int> {
        val aspect = max(widthDp, 1f) / (max(heightDp, 1f) * SPLIT_COVER)
        val band = FractionRect(0f, (fadeStart / SPLIT_COVER).coerceIn(0f, 0.99f), 1f, 1f)
        return (listOf(tone or OPAQUE) + bandCovers(grid, aspect, band)).distinct()
    }

    /** The status bar plus the top bar, in dp; the header band is this tall. */
    const val HEADER_DP = 112f

    /** Used until the title, text column or headline has been measured. */
    const val DEFAULT_TITLE_TOP = 0.5f
    const val DEFAULT_TEXT_LEFT = 0.42f
    const val DEFAULT_HEADLINE_BOTTOM = 0.4f

    /** Magazine's control panel starts here; Cinema's cover and Split tone's cover cover this much of the height. */
    const val MAGAZINE_PANEL_TOP = 0.62f
    const val CINEMA_COVER = 0.62f
    const val SPLIT_COVER = 0.74f

    /** The part of the source (fractions of its width and height) a centred crop into a view of [viewAspect] shows. */
    fun cropWindow(srcAspect: Float, viewAspect: Float): FractionRect {
        if (srcAspect <= 0f || viewAspect <= 0f) return FractionRect.FULL
        return if (srcAspect > viewAspect) {
            val w = viewAspect / srcAspect
            val l = (1f - w) / 2f
            FractionRect(l, 0f, l + w, 1f)
        } else {
            val h = srcAspect / viewAspect
            val t = (1f - h) / 2f
            FractionRect(0f, t, 1f, t + h)
        }
    }

    /** [band] (fractions of the view) mapped to fractions of the source, given the visible [window]. */
    fun toSource(window: FractionRect, band: FractionRect): FractionRect = FractionRect(
        window.left + band.left.coerceIn(0f, 1f) * window.width,
        window.top + band.top.coerceIn(0f, 1f) * window.height,
        window.left + band.right.coerceIn(0f, 1f) * window.width,
        window.top + band.bottom.coerceIn(0f, 1f) * window.height,
    )

    /** The colours of the cells of [grid] that overlap [src] (fractions of the source); at least one cell. */
    fun cellColors(grid: CoverGrid, src: FractionRect): IntArray {
        val c0 = floor(src.left * grid.cols).toInt().coerceIn(0, grid.cols - 1)
        val c1 = (ceil(src.right * grid.cols).toInt() - 1).coerceIn(c0, grid.cols - 1)
        val r0 = floor(src.top * grid.rows).toInt().coerceIn(0, grid.rows - 1)
        val r1 = (ceil(src.bottom * grid.rows).toInt() - 1).coerceIn(r0, grid.rows - 1)
        val out = IntArray((c1 - c0 + 1) * (r1 - r0 + 1))
        var i = 0
        for (r in r0..r1) for (c in c0..c1) out[i++] = grid.argb[r * grid.cols + c] or OPAQUE
        return out
    }

    /** Only with at least this many cells is the single darkest and the single lightest one set aside. */
    const val MIN_CELLS_TO_TRIM = 4

    /**
     * The darkest and the lightest colour of [colors] by luminance (one colour when they coincide), setting aside at most
     * one cell at each end: a stray pixel is not a reason for a scrim, but a small logo under the title (a few cells) is,
     * because text must stay readable wherever it lands.
     */
    fun extremes(colors: IntArray): List<Int> {
        if (colors.isEmpty()) return UNKNOWN_COVERS
        val sorted = colors.map { it or OPAQUE }.sortedBy { SplitToneMath.luminance(it) }
        val trim = if (sorted.size >= MIN_CELLS_TO_TRIM) 1 else 0
        val lo = sorted[trim]
        val hi = sorted[sorted.size - 1 - trim]
        return if (lo == hi) listOf(lo) else listOf(lo, hi)
    }

    /** The colours a scrim has to survive in [band] of a view with [viewAspect] showing [grid]; both extremes while the grid is unknown. */
    fun bandCovers(grid: CoverGrid?, viewAspect: Float, band: FractionRect): List<Int> {
        if (grid == null) return UNKNOWN_COVERS
        val src = toSource(cropWindow(grid.aspect, viewAspect), band)
        return extremes(cellColors(grid, src))
    }

    /**
     * The colours a scrim has to survive when text can sit anywhere in the view (the Lyrics, Up next and Related
     * panels): every distinct cell of everything the crop shows, none set aside (unlike [extremes], a single bright or
     * dark patch counts, because a lyric line can land on it). Not just the luminance extremes: scrim and text are
     * composited per channel, so a saturated mid-luminance cell (a pure blue) can need more than both. Detail finer
     * than a cell is not covered. Both extremes while the grid is unknown.
     */
    fun fullViewCovers(grid: CoverGrid?, viewAspect: Float): List<Int> {
        if (grid == null) return UNKNOWN_COVERS
        val colors = cellColors(grid, toSource(cropWindow(grid.aspect, viewAspect), FractionRect.FULL))
        if (colors.isEmpty()) return UNKNOWN_COVERS
        return colors.map { it or OPAQUE }.distinct()
    }

    /**
     * What the Lyrics, Up next and Related panels have to survive: [covers] (every colour the layer of [mode] shows
     * anywhere), and the colours under the status bar ([statusCovers]) and the navigation bar ([navCovers]).
     */
    data class PanelPlan(val covers: List<Int>, val statusCovers: List<Int>, val navCovers: List<Int>)

    /**
     * The colours of the layer [mode] paints, for a view of [widthDp] x [heightDp] with the cover [grid]: every distinct
     * cell the cover shows (cropped into the box the style gives it: the whole view, the top 62% for Cinema, the top 74%
     * for Split tone) plus the flat colours it paints: the theme [surface] under Cinema (below the cover), Magazine and
     * Polaroid, and the Split tone [tone] (null while unknown: then the surface). The layer's own scrims only move
     * colours towards the surface, so they are not counted.
     */
    fun panelPlan(mode: CoverMode, grid: CoverGrid?, widthDp: Float, heightDp: Float, surface: Int, tone: Int?): PanelPlan {
        val w = max(widthDp, 1f)
        val h = max(heightDp, 1f)
        val coverFrac = when (mode) {
            CoverMode.Cinema -> CINEMA_COVER
            CoverMode.SplitTone -> SPLIT_COVER
            else -> 1f
        }
        val aspect = w / (h * coverFrac)
        val below = if (mode == CoverMode.SplitTone) tone ?: surface else surface
        val flat = when (mode) {
            CoverMode.Cinema, CoverMode.SplitTone, CoverMode.Magazine, CoverMode.Polaroid -> listOf(below or OPAQUE)
            else -> emptyList()
        }
        val covers = (fullViewCovers(grid, aspect) + flat).distinct()
        val (topBand, bottomBand) = fullViewBarBands(h)
        val status = bandCovers(grid, aspect, FractionRect(0f, 0f, 1f, (topBand.bottom / coverFrac).coerceIn(0.01f, 1f)))
        val nav = if (coverFrac < 1f && bottomBand.top >= coverFrac) listOf(below or OPAQUE)
        else bandCovers(grid, aspect, FractionRect(0f, (bottomBand.top / coverFrac).coerceIn(0f, 0.99f), 1f, 1f)) + (if (coverFrac < 1f) flat else emptyList())
        return PanelPlan(covers, status, nav)
    }

    /** The bands under the status bar and under the navigation bar in the full view (fractions of the view), for the bar icons. */
    fun fullViewBarBands(heightDp: Float): Pair<FractionRect, FractionRect> {
        val h = max(heightDp, 1f)
        val top = (HEADER_DP / h).coerceIn(0.05f, 0.45f)
        val bottom = (NAV_BAND_DP / h).coerceIn(0.05f, 0.45f)
        return FractionRect(0f, 0f, 1f, top) to FractionRect(0f, 1f - bottom, 1f, 1f)
    }

    /** The bottom band that counts for the navigation bar icons, in dp. */
    const val NAV_BAND_DP = 96f

    /**
     * The header and text bands of [mode] on a layer of [widthDp] x [heightDp]. The measured [titleTop],
     * [textEdge] (landscape: the column's edge facing the cover, its left edge, or its right edge when [rtl]) and
     * [headlineBottom] (Magazine) are fractions of the layer, null until measured. Landscape
     * Poster has its text column on the end side; Cinema and Split tone crop the cover to the top part of the screen,
     * so their bands are in fractions of that part.
     */
    fun plan(
        mode: CoverMode,
        landscape: Boolean,
        widthDp: Float,
        heightDp: Float,
        titleTop: Float?,
        textEdge: Float?,
        headlineBottom: Float?,
        rtl: Boolean = false,
    ): BandPlan {
        val w = max(widthDp, 1f)
        val h = max(heightDp, 1f)
        val hf = (HEADER_DP / h).coerceIn(0.08f, 0.45f)
        val full = FractionRect(0f, 0f, 1f, hf)
        if (landscape) {
            // The text column is on the end side: the right in LTR, the left in RTL (then the band is mirrored).
            val text = if (rtl) FractionRect(0f, hf, textEdge ?: (1f - DEFAULT_TEXT_LEFT), 1f) else FractionRect(textEdge ?: DEFAULT_TEXT_LEFT, hf, 1f, 1f)
            return BandPlan(w / h, full, text)
        }
        return when (mode) {
            CoverMode.Magazine -> BandPlan(
                w / h, FractionRect(0f, 0f, 1f, max(hf, headlineBottom ?: DEFAULT_HEADLINE_BOTTOM)),
                FractionRect(0f, MAGAZINE_PANEL_TOP, 1f, 1f),
            )
            CoverMode.Cinema -> {
                val ch = h * CINEMA_COVER
                BandPlan(
                    w / ch, FractionRect(0f, 0f, 1f, (HEADER_DP / ch).coerceIn(0.1f, 1f)),
                    FractionRect(0f, ((titleTop ?: DEFAULT_TITLE_TOP) / CINEMA_COVER).coerceIn(0f, 0.98f), 1f, 1f),
                )
            }
            CoverMode.SplitTone -> {
                val ch = h * SPLIT_COVER
                BandPlan(w / ch, FractionRect(0f, 0f, 1f, (HEADER_DP / ch).coerceIn(0.1f, 1f)), FractionRect(0f, 0.85f, 1f, 1f))
            }
            else -> BandPlan(w / h, full, FractionRect(0f, titleTop ?: DEFAULT_TITLE_TOP, 1f, 1f))
        }
    }

    /** A measured text edge, rounded so the band only grows: down for an LTR left edge, up for an RTL right edge. */
    fun quantizeEdge(v: Float?, rtl: Boolean): Float? =
        if (rtl) v?.let { 1f - floor((1f - it) * 50f) / 50f } else quantizeDown(v)

    /** [v] rounded down to a multiple of 0.02, so a layout that moves by a pixel does not re-solve the scrims; null stays null. */
    fun quantizeDown(v: Float?): Float? = v?.let { floor(it * 50f) / 50f }

    private const val OPAQUE = 0xFF000000.toInt()
}

/**
 * Alpha profile of a scrim along one axis of its layer as (position 0..1, alpha) points: [alpha] from the start edge to
 * [hold], then a smooth ease to 0 over [ramp]. Used for the header scrim (start = top).
 */
internal fun startScrimProfile(alpha: Float, hold: Float, ramp: Float): List<Pair<Float, Float>> {
    val h = hold.coerceIn(0f, 1f)
    return monotonic(listOf(0f to alpha, h to alpha) + easeStops(h, alpha, h + ramp, 0f) + (1f to 0f))
}

/**
 * Alpha profile of a scrim that is 0 at the start edge, eases in over [ramp] to [alpha] at [holdStart] and stays solid
 * to the end edge. Used where the text sits at the end of the axis (bottom of the screen, or the right in landscape).
 */
internal fun endScrimProfile(alpha: Float, holdStart: Float, ramp: Float): List<Pair<Float, Float>> {
    val s = holdStart.coerceIn(0f, 1f)
    return monotonic(listOf(0f to 0f) + easeStops(s - ramp, 0f, s, alpha) + (s to alpha) + (1f to alpha))
}

/** Cinema's profile over its cover: header hold, clear middle, then in to [bottomAlpha] at [textTop] and on to fully solid at the cover's lower edge. */
internal fun cinemaScrimProfile(topAlpha: Float, headerHold: Float, bottomAlpha: Float, textTop: Float, ramp: Float): List<Pair<Float, Float>> {
    val top = startScrimProfile(topAlpha, headerHold, ramp).dropLast(1)
    val s = textTop.coerceIn(0f, 1f)
    return monotonic(top + easeStops(s - ramp, 0f, s, bottomAlpha) + (s to bottomAlpha) + (1f to 1f))
}

private fun easeStops(from: Float, fromAlpha: Float, to: Float, toAlpha: Float, steps: Int = 6): List<Pair<Float, Float>> =
    List(steps + 1) { i ->
        val t = i / steps.toFloat()
        val e = t * t * (3f - 2f * t)
        (from + (to - from) * t) to (fromAlpha + (toAlpha - fromAlpha) * e)
    }

/** Positions clamped to 0..1 and never decreasing, as a gradient needs. */
private fun monotonic(points: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
    var last = 0f
    return points.map { (p, a) ->
        last = max(last, p.coerceIn(0f, 1f))
        last to a.coerceIn(0f, 1f)
    }
}

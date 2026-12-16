package de.yurtemre.sonora.ui.screens.settings.appearance

import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.shared.model.PlayerBackdrop
import de.yurtemre.sonora.ui.screens.nowplaying.ignoresBackdrop
import kotlin.math.abs

/** Pure logic of the full-screen style preview: which page shows which style, and what "Use this style" saves. */
internal object StylePreviewPaging {
    val styles: List<NowPlayingStyle> get() = NowPlayingStyle.entries

    /** The page that shows [style]; an unknown style opens on the first page. */
    fun pageOf(style: NowPlayingStyle): Int = styles.indexOf(style).coerceAtLeast(0)

    /** The style on [page]; an out-of-range page is clamped. */
    fun styleAt(page: Int): NowPlayingStyle = styles[page.coerceIn(0, styles.lastIndex)]

    /** Whether [page] shows the style that is saved right now (it gets the check badge). */
    fun isSaved(page: Int, saved: NowPlayingStyle): Boolean = styleAt(page) == saved

    /** The page [delta] away from [page], or null at either end (no previous/next accessibility action there). */
    fun neighbour(page: Int, delta: Int): Int? = (page + delta).takeIf { it in styles.indices }

    /** The background to save with the style: a style whose cover covers the screen leaves the saved background alone. */
    fun backdropToSave(style: NowPlayingStyle, previewed: PlayerBackdrop, saved: PlayerBackdrop): PlayerBackdrop =
        if (style.ignoresBackdrop) saved else previewed

    /** Whether "Use this style" would change anything. */
    fun changes(style: NowPlayingStyle, previewed: PlayerBackdrop, savedStyle: NowPlayingStyle, savedBackdrop: PlayerBackdrop): Boolean =
        style != savedStyle || backdropToSave(style, previewed, savedBackdrop) != savedBackdrop
}

/** The depth effect of a page that is [offset] pages away from the settled one (0 = centred, +-1 = a neighbour). */
internal object StylePreviewDepth {
    const val NEIGHBOUR_SCALE = 0.88f
    const val NEIGHBOUR_ALPHA = 0.6f
    /** How much of a page's width the cover layer lags behind the controls while swiping. */
    const val COVER_LAG = 0.18f

    private fun distance(offset: Float) = abs(offset).coerceIn(0f, 1f)

    fun scale(offset: Float, reduceMotion: Boolean): Float =
        if (reduceMotion) 1f else 1f + (NEIGHBOUR_SCALE - 1f) * distance(offset)

    /** Under reduce motion the pages crossfade instead of moving, so the alpha falls to zero. */
    fun alpha(offset: Float, reduceMotion: Boolean): Float =
        if (reduceMotion) 1f - distance(offset) else 1f + (NEIGHBOUR_ALPHA - 1f) * distance(offset)

    /** Rounded corners grow from 0 (centred) to [maxRadius] (a neighbour). */
    fun cornerRadius(offset: Float, maxRadius: Float): Float = maxRadius * distance(offset)

    /** Sideways shift of the cover layer in px for a page of [pageWidth]; zero under reduce motion. */
    fun coverShift(offset: Float, pageWidth: Float, reduceMotion: Boolean): Float =
        if (reduceMotion) 0f else offset * pageWidth * COVER_LAG
}

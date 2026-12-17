package de.yurtemre.sonora.shared.library

/**
 * Pinch-to-zoom for the album grid: the column count steps between [MIN] and [MAX]. Pure, so the gesture code in the
 * UI only feeds it the accumulated pinch scale.
 */
object GridZoom {
    const val MIN = 2
    const val MAX = 5

    /** Spreading the fingers by this factor (or more) is one step towards bigger tiles (fewer columns). */
    const val ZOOM_IN_THRESHOLD = 1.25f

    /** Pinching in by this factor (or less) is one step towards smaller tiles (more columns). */
    const val ZOOM_OUT_THRESHOLD = 0.8f

    /** Stored value meaning "automatic": adaptive tile width, as before the setting existed. */
    const val AUTO = 0

    fun clamp(columns: Int): Int = columns.coerceIn(MIN, MAX)

    /** A stored value: [AUTO] stays automatic, anything else is clamped to [MIN]..[MAX]. */
    fun normalize(stored: Int?): Int = if (stored == null || stored == AUTO) AUTO else clamp(stored)

    /** The column count after a pinch of accumulated [scale] from [current] columns; unchanged inside the dead zone. */
    fun step(current: Int, scale: Float): Int = when {
        scale >= ZOOM_IN_THRESHOLD -> clamp(current - 1)
        scale <= ZOOM_OUT_THRESHOLD -> clamp(current + 1)
        else -> clamp(current)
    }

    /** True once [scale] is far enough from 1 to count as a step (the gesture then resets its accumulator). */
    fun isStep(scale: Float): Boolean = scale >= ZOOM_IN_THRESHOLD || scale <= ZOOM_OUT_THRESHOLD

    // ---- Lists that can become grids (Artists): the stored value is LIST (0, the default) or 2..5 columns. ----

    /** Stored value meaning "the plain list", the look before the Artists grid existed. */
    const val LIST = 0

    /** A stored list-or-grid value: [LIST] stays the list, anything else is clamped to [MIN]..[MAX]. */
    fun normalizeListOrGrid(stored: Int?): Int = if (stored == null || stored == LIST) LIST else clamp(stored)

    /**
     * Like [step] but one level beyond [MIN] is the list: spreading from 2 columns (or from the list) stays or goes
     * to the list, and pinching in from the list gives [MIN] columns.
     */
    fun stepListOrGrid(current: Int, scale: Float): Int {
        val level = if (current == LIST) MIN - 1 else clamp(current) // the list sits one step "bigger" than MIN
        val next = when {
            scale >= ZOOM_IN_THRESHOLD -> level - 1
            scale <= ZOOM_OUT_THRESHOLD -> level + 1
            else -> level
        }.coerceIn(MIN - 1, MAX)
        return if (next < MIN) LIST else next
    }
}

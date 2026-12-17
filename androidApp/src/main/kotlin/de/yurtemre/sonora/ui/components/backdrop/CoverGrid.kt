package de.yurtemre.sonora.ui.components.backdrop

/**
 * A coarse picture of a cover: [cols] x [rows] cells of average colour (opaque ARGB, row-major) covering the whole
 * source, which had the aspect ratio [aspect] (width / height). It is built once from the same downscaled bitmap as
 * the corner palette and lets the cover styles ask what a band of the cover looks like once it is cropped to the
 * screen, instead of guessing from the four corners of the uncropped image.
 */
internal class CoverGrid(val cols: Int, val rows: Int, val argb: IntArray, val aspect: Float) {
    init {
        require(cols > 0 && rows > 0 && argb.size == cols * rows) { "grid size" }
    }

    companion object {
        /** The longest side of a grid, in cells. */
        const val SIZE = 32
        private const val OPAQUE = 0xFF000000.toInt()
        private const val UNKNOWN = 0xFF808080.toInt()
        private const val MIN_ALPHA = 16

        /** The grid of [pixels] (row-major, [width] x [height]); transparent pixels are skipped; null for an empty image. */
        fun from(pixels: IntArray, width: Int, height: Int): CoverGrid? {
            if (width <= 0 || height <= 0 || pixels.size < width.toLong() * height) return null
            val cols = minOf(SIZE, width)
            val rows = minOf(SIZE, height)
            val out = IntArray(cols * rows)
            for (row in 0 until rows) {
                val y0 = row * height / rows
                val y1 = maxOf(y0 + 1, (row + 1) * height / rows)
                for (col in 0 until cols) {
                    val x0 = col * width / cols
                    val x1 = maxOf(x0 + 1, (col + 1) * width / cols)
                    var sr = 0L
                    var sg = 0L
                    var sb = 0L
                    var n = 0
                    for (y in y0 until minOf(y1, height)) for (x in x0 until minOf(x1, width)) {
                        val px = pixels[y * width + x]
                        if ((px ushr 24) < MIN_ALPHA) continue
                        sr += (px ushr 16) and 0xFF
                        sg += (px ushr 8) and 0xFF
                        sb += px and 0xFF
                        n++
                    }
                    out[row * cols + col] = if (n == 0) UNKNOWN else
                        OPAQUE or ((sr / n).toInt() shl 16) or ((sg / n).toInt() shl 8) or (sb / n).toInt()
                }
            }
            return CoverGrid(cols, rows, out, width.toFloat() / height)
        }
    }
}

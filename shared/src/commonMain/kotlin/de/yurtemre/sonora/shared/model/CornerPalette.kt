package de.yurtemre.sonora.shared.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** The four corner colours (ARGB) of a cover, used by the Now Playing backdrops. */
data class CornerPalette(val topStart: Int, val topEnd: Int, val bottomStart: Int, val bottomEnd: Int)

/** Pure colour maths for [CornerPalette], used by the backdrop renderer. */
object CornerColors {
    private const val MIN_ALPHA = 16
    private const val FLAT_TOLERANCE = 24
    private const val ACCENT_MIX = 0.35f
    private const val SCRIM_MIN = 0.35f
    private const val SCRIM_MAX = 0.92f

    /** Averages a [patch] fraction square at each corner of [argb] (row-major, [width] x [height]), skipping transparent pixels; null for an empty image. */
    fun extract(argb: IntArray, width: Int, height: Int, patch: Float = 0.15f): CornerPalette? {
        if (width <= 0 || height <= 0 || argb.size < width.toLong() * height) return null
        val pw = (width * patch).roundToInt().coerceIn(1, width)
        val ph = (height * patch).roundToInt().coerceIn(1, height)
        val xs = intArrayOf(0, width - pw)
        val ys = intArrayOf(0, height - ph)
        // Order: top start, top end, bottom start, bottom end.
        val avgs = arrayOfNulls<Int>(4)
        val sums = Array(4) { LongArray(4) }
        val counts = IntArray(4)
        for (c in 0 until 4) {
            val x0 = xs[c % 2]
            val y0 = ys[c / 2]
            for (y in y0 until y0 + ph) for (x in x0 until x0 + pw) {
                val px = argb[y * width + x]
                if (alpha(px) < MIN_ALPHA) continue
                sums[c][0] += red(px).toLong(); sums[c][1] += green(px).toLong(); sums[c][2] += blue(px).toLong()
                counts[c]++
            }
            if (counts[c] > 0) {
                val n = counts[c]
                avgs[c] = pack(255, (sums[c][0] / n).toInt(), (sums[c][1] / n).toInt(), (sums[c][2] / n).toInt())
            }
        }
        val known = avgs.filterNotNull()
        if (known.isEmpty()) return null
        val fallback = pack(255, known.map { red(it) }.average().roundToInt(), known.map { green(it) }.average().roundToInt(), known.map { blue(it) }.average().roundToInt())
        return CornerPalette(avgs[0] ?: fallback, avgs[1] ?: fallback, avgs[2] ?: fallback, avgs[3] ?: fallback)
    }

    /** Covers with a flat border (corners nearly equal): mixes [seed] 35% into the two bottom corners. */
    fun withAccent(p: CornerPalette, seed: Int?): CornerPalette {
        if (seed == null) return p
        val corners = listOf(p.topStart, p.topEnd, p.bottomStart, p.bottomEnd)
        val flat = corners.all { a -> corners.all { b -> maxChannelDistance(a, b) <= FLAT_TOLERANCE } }
        if (!flat) return p
        return p.copy(bottomStart = mix(p.bottomStart, seed, ACCENT_MIX), bottomEnd = mix(p.bottomEnd, seed, ACCENT_MIX))
    }

    /** Bilinear blend of the four corners at (x, y) in 0..1, origin top start. */
    fun bilinear(p: CornerPalette, x: Float, y: Float): Int {
        val fx = x.coerceIn(0f, 1f)
        val fy = y.coerceIn(0f, 1f)
        fun channel(shift: Int): Int {
            val tl = (p.topStart ushr shift) and 0xFF
            val tr = (p.topEnd ushr shift) and 0xFF
            val bl = (p.bottomStart ushr shift) and 0xFF
            val br = (p.bottomEnd ushr shift) and 0xFF
            val top = tl + (tr - tl) * fx
            val bottom = bl + (br - bl) * fx
            return (top + (bottom - top) * fy).roundToInt().coerceIn(0, 255)
        }
        return pack(channel(24), channel(16), channel(8), channel(0))
    }

    /** Smallest alpha of [surface] over the palette that gives [onSurface] at least [minContrast]:1, clamped to 0.35..0.92. */
    fun scrimAlpha(p: CornerPalette, surface: Int, onSurface: Int, minContrast: Double = 4.5): Float {
        val corners = listOf(p.topStart, p.topEnd, p.bottomStart, p.bottomEnd)
        val average = pack(
            255,
            corners.map { red(it) }.average().roundToInt(),
            corners.map { green(it) }.average().roundToInt(),
            corners.map { blue(it) }.average().roundToInt(),
        )
        val backgrounds = corners + average
        val fgLum = luminance(onSurface)
        for (step in 35..92) {
            val a = step / 100f
            val worst = backgrounds.minOf { contrast(fgLum, luminance(over(surface, it, a))) }
            if (worst >= minContrast) return a
        }
        return SCRIM_MAX
    }

    private fun alpha(c: Int) = (c ushr 24) and 0xFF
    private fun red(c: Int) = (c ushr 16) and 0xFF
    private fun green(c: Int) = (c ushr 8) and 0xFF
    private fun blue(c: Int) = c and 0xFF
    private fun pack(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b

    private fun maxChannelDistance(a: Int, b: Int) =
        max(abs(red(a) - red(b)), max(abs(green(a) - green(b)), abs(blue(a) - blue(b))))

    /** [t] of [b] mixed into [a], opaque result. */
    private fun mix(a: Int, b: Int, t: Float): Int {
        fun m(x: Int, y: Int) = (x + (y - x) * t).roundToInt().coerceIn(0, 255)
        return pack(255, m(red(a), red(b)), m(green(a), green(b)), m(blue(a), blue(b)))
    }

    /** [surface] (its colour only) drawn at [a] over the opaque [background]. */
    private fun over(surface: Int, background: Int, a: Float): Int {
        fun m(s: Int, b: Int) = (s * a + b * (1f - a)).roundToInt().coerceIn(0, 255)
        return pack(255, m(red(surface), red(background)), m(green(surface), green(background)), m(blue(surface), blue(background)))
    }

    /** WCAG 2.x relative luminance. */
    private fun luminance(c: Int): Double {
        fun lin(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin(red(c)) + 0.7152 * lin(green(c)) + 0.0722 * lin(blue(c))
    }

    private fun contrast(l1: Double, l2: Double) = (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
}

package de.yurtemre.sonora.shared.audio.analysis

import de.yurtemre.sonora.shared.model.SongShape
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Finds where the intro of a song ends and its outro begins (D-172), from the stored level over time alone, so songs that
 * are already analysed need no other look.
 *
 * An intro is a stretch at the start that is clearly emptier than the body of the song, and ends in a step after which
 * the song stays fuller. An outro is the same from the end. Silence does not count as either, and neither does a fade,
 * which has no step. Many songs have none, and then none is named. Pure.
 *
 * The thresholds were set on the curves of 103 songs; where both are found, the step agrees with a border that
 * [MomentDetector] finds in the spectrum for most of them.
 */
internal object SongEnds {
    /** In file time; null = the song has none, or not clearly. */
    class Ends(val introEndMs: Long?, val outroStartMs: Long?)

    fun find(shape: SongShape): Ends {
        val levels = levels(shape) ?: return Ends(null, null)
        val n = levels[0].size
        val intro = introEnd(levels, MIN_INTRO)
        val outro = introEnd(Array(levels.size) { levels[it].reversedArray() }, MIN_OUTRO)?.let { n - it }
        return Ends(intro?.let { it * BLOCK_MS }, outro?.let { it * BLOCK_MS })
    }

    /** Power per band and half second. */
    private fun levels(shape: SongShape): Array<DoubleArray>? {
        val bands = shape.bands ?: return null
        val n = (shape.lengthMs / BLOCK_MS).toInt()
        if (n < MIN_BLOCKS || shape.points == 0) return null
        return Array(SongShape.BANDS) { b ->
            DoubleArray(n) { i ->
                val from = (i.toLong() * shape.points / n).toInt()
                val to = max(from + 1, ((i + 1L) * shape.points / n).toInt())
                (from until to).sumOf { power(bands[it * SongShape.BANDS + b]) } / (to - from)
            }
        }
    }

    private fun power(byte: Byte): Double {
        val v = byte.toInt() and 0xFF
        return if (v == 0) 0.0 else 10.0.pow((SongShape.FLOOR_DB - SongShape.FLOOR_DB * v / 255) / 10)
    }

    private fun introEnd(power: Array<DoubleArray>, least: Int): Int? {
        val n = power[0].size
        val all = DoubleArray(n) { i -> db(power.sumOf { it[i] }) }
        val top = percentile(all, 0, n, 0.95)
        if (top < SILENT_DB) return null
        val start = all.indexOfFirst { it > top - SILENCE_BELOW_DB }
        val end = all.indexOfLast { it > top - SILENCE_BELOW_DB } + 1
        // How much each band misses to the body of the song. A band that is always faint says nothing.
        val missing = DoubleArray(n)
        var used = 0
        for (band in power) {
            val level = DoubleArray(n) { db(band[it]) }
            val body = percentile(level, start, end, 0.6)
            if (body <= top - FAINT_BAND_DB) continue
            used++
            for (i in 0 until n) missing[i] += (body - level[i]).coerceIn(-3.0, 15.0)
        }
        if (used == 0) return null
        for (i in 0 until n) missing[i] /= used.toDouble()
        val last = min(start + min(((end - start) * MAX_SHARE).toInt(), MAX_LENGTH), n - AFTER)
        // First a song that is complete after the step, else one that goes on building up from there.
        return bestStep(missing, all, start, start + least..last) { before -> min(2.5, before * 0.5) to 4.0 }
            ?: bestStep(missing, all, start, start + least..last) { before ->
                if (before >= 8.0) before * 0.62 to max(4.0, before * 0.7) else min(2.5, before * 0.5) to 4.0
            }
    }

    /** [allowed]: what may still be missing after the step, in the middle and at the 75th percentile. */
    private fun bestStep(missing: DoubleArray, all: DoubleArray, start: Int, at: IntRange, allowed: (before: Double) -> Pair<Double, Double>): Int? {
        var best: Int? = null
        var bestStep = MIN_STEP_DB
        for (t in at) {
            val before = percentile(missing, start, t, 0.5)
            if (before < MIN_MISSING_DB || percentile(missing, start, t, 0.2) < 2.0) continue
            val (middle, most) = allowed(before)
            if (percentile(missing, t, t + AFTER, 0.5) > middle || percentile(missing, t, t + AFTER, 0.75) > most) continue
            if (percentile(missing, t - NEAR, t, 0.5) < MIN_MISSING_AT_STEP_DB || isFade(all, start, t)) continue
            var step = 0.0
            for (k in 0 until NEAR) step += missing[t - 1 - k] - missing[t + k]
            step /= NEAR
            if (step > bestStep || best == null && step == bestStep) {
                best = t
                bestStep = step
            }
        }
        return best
    }

    /** A fade has changed as much just before [t] as it does at [t]; a step has not. */
    private fun isFade(all: DoubleArray, start: Int, t: Int): Boolean {
        fun mean(from: Int, to: Int) = (from until to).sumOf { all[it] } / (to - from)
        val before = mean(t - NEAR, t)
        val earlier = mean(max(start, t - 2 * NEAR), t - NEAR)
        return before - earlier > MAX_FADE_SHARE * (mean(t, t + NEAR) - before)
    }

    private fun db(power: Double) = 10 * log10(power + 1e-9)

    private fun percentile(x: DoubleArray, from: Int, to: Int, p: Double): Double {
        val sorted = x.copyOfRange(from, to)
        sorted.sort()
        val at = p * (sorted.size - 1)
        val lo = at.toInt()
        val hi = min(ceil(at).toInt(), sorted.size - 1)
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (at - lo)
    }

    private const val BLOCK_MS = 500L
    /** Blocks: 1 min, 5 s, 7 s, 2 min, 4 s and 12 s. */
    private const val MIN_BLOCKS = 120
    private const val MIN_INTRO = 10
    private const val MIN_OUTRO = 14
    private const val MAX_LENGTH = 240
    private const val NEAR = 8
    private const val AFTER = 24
    private const val MAX_SHARE = 0.35
    private const val SILENT_DB = -45.0
    private const val SILENCE_BELOW_DB = 35.0
    private const val FAINT_BAND_DB = 40.0
    private const val MIN_MISSING_DB = 4.0
    private const val MIN_MISSING_AT_STEP_DB = 3.5
    private const val MIN_STEP_DB = 3.0
    private const val MAX_FADE_SHARE = 0.9
}

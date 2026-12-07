package de.yurtemre.sonora.shared.audio.analysis

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Tempo from an onset-strength envelope: the lag with the strongest autocorrelation between 60 and 180 BPM.
 * Autocorrelation cannot tell a tempo from its half or double, so peaks inside 80..160 BPM are preferred and a peak
 * below 80 is doubled when the autocorrelation at the double tempo is nearly as strong. Pure and allocation-light.
 */
object TempoEstimator {
    const val MIN_BPM = 60.0
    const val MAX_BPM = 180.0
    const val PREFERRED_MIN_BPM = 80.0
    const val PREFERRED_MAX_BPM = 160.0

    /** Less envelope than this (seconds) is too little to hear a pulse in. */
    const val MIN_SECONDS = 10.0

    /** Below this pulse strength the song is stored without a tempo. */
    const val MIN_CONFIDENCE = 0.2

    /** Mean onset strength under which nothing is happening (a pure tone, near silence). */
    private const val MIN_MEAN_FLUX = 0.02
    private const val OUTSIDE_PREFERRED_WEIGHT = 0.85
    private const val DOUBLE_RATIO = 0.7

    class Estimate(val bpm: Double?, val confidence: Double)

    private val NONE = Estimate(null, 0.0)

    /** [env] holds [count] onset strengths at [fps] frames per second. */
    fun estimate(env: FloatArray, count: Int, fps: Double): Estimate {
        if (fps <= 0.0 || count < MIN_SECONDS * fps) return NONE
        var total = 0.0
        for (i in 0 until count) total += env[i]
        if (total / count < MIN_MEAN_FLUX) return NONE

        // Keep what stands out from the last second, so a loud passage does not read as a beat of its own.
        val win = max(1, fps.roundToInt())
        val prefix = DoubleArray(count + 1)
        for (i in 0 until count) prefix[i + 1] = prefix[i] + env[i]
        val rect = DoubleArray(count)
        for (i in 0 until count) {
            val lo = max(0, i - win / 2)
            val hi = min(count, i + win / 2 + 1)
            rect[i] = max(0.0, env[i] - (prefix[hi] - prefix[lo]) / (hi - lo))
        }
        // A 1-2-1 blur: a beat that falls between two frames still lines up with the next one at a whole-frame lag.
        val e = DoubleArray(count)
        var mean = 0.0
        for (i in 0 until count) {
            val left = if (i > 0) rect[i - 1] else 0.0
            val right = if (i < count - 1) rect[i + 1] else 0.0
            e[i] = 0.25 * left + 0.5 * rect[i] + 0.25 * right
            mean += e[i]
        }
        mean /= count
        var energy = 0.0
        for (i in 0 until count) {
            e[i] -= mean
            energy += e[i] * e[i]
        }
        if (energy <= 1e-12) return NONE

        val lagLo = max(2, floor(fps * 60.0 / MAX_BPM).toInt())
        val lagHi = ceil(fps * 60.0 / MIN_BPM).toInt()
        val maxLag = 2 * lagHi + 1
        if (maxLag + 2 >= count / 2) return NONE
        // r[l]: autocorrelation at lag l, 1.0 at lag 0, corrected for the shrinking overlap.
        val r = DoubleArray(maxLag + 2)
        for (l in lagLo - 1..maxLag + 1) {
            var s = 0.0
            for (i in 0 until count - l) s += e[i] * e[i + l]
            r[l] = s / energy * count / (count - l)
        }

        var best = -1
        var bestScore = 0.0
        for (l in lagLo..lagHi) {
            if (r[l] < r[l - 1] || r[l] < r[l + 1]) continue // not a peak
            val bpm = 60.0 * fps / l
            val weight = if (bpm in PREFERRED_MIN_BPM..PREFERRED_MAX_BPM) 1.0 else OUTSIDE_PREFERRED_WEIGHT
            val score = r[l] * weight
            if (score > bestScore) {
                bestScore = score
                best = l
            }
        }
        if (best < 0) return NONE

        // Octave: a slow peak whose double tempo is almost as strong is most likely half-time.
        if (60.0 * fps / best < PREFERRED_MIN_BPM) {
            val half = (best / 2.0).roundToInt()
            var alt = -1
            for (l in max(lagLo, half - 1)..half + 1) {
                if (r[l] >= r[l - 1] && r[l] >= r[l + 1] && (alt < 0 || r[l] > r[alt])) alt = l
            }
            if (alt >= 0 && r[alt] >= DOUBLE_RATIO * r[best]) best = alt
        }

        val confidence = r[best].coerceIn(0.0, 1.0)
        if (confidence < MIN_CONFIDENCE) return Estimate(null, confidence)
        // Parabola through the peak and its neighbours: the lag is a whole number of frames, the tempo is not.
        val a = r[best - 1]
        val b = r[best]
        val c = r[best + 1]
        val denom = a - 2.0 * b + c
        val offset = if (denom < 0.0) (0.5 * (a - c) / denom).coerceIn(-1.0, 1.0) else 0.0
        val bpm = (60.0 * fps / (best + offset)).coerceIn(MIN_BPM, MAX_BPM)
        return Estimate(bpm, confidence)
    }
}

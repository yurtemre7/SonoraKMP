package de.yurtemre.sonora.shared.audio.analysis

import de.yurtemre.sonora.shared.model.SongShape
import kotlin.math.log10
import kotlin.math.roundToInt

/**
 * Bass, mid and treble level over a whole song in [SongShape.MIN_POINTS]..2 * MIN_POINTS points, however long it is and
 * without knowing the length ahead: when the points run out, neighbours are merged and each new one covers twice the time.
 */
internal class ShapeRecorder {
    private val sums = DoubleArray(CAPACITY * SongShape.BANDS)
    private var points = 0
    private var framesPerPoint = 1
    private var framesInLast = 0

    fun add(low: Double, mid: Double, high: Double) {
        if (framesInLast == framesPerPoint || points == 0) {
            if (points == CAPACITY) merge()
            points++
            framesInLast = 0
        }
        val at = (points - 1) * SongShape.BANDS
        sums[at] += low
        sums[at + 1] += mid
        sums[at + 2] += high
        framesInLast++
    }

    private fun merge() {
        for (p in 0 until CAPACITY / 2) for (b in 0 until SongShape.BANDS) {
            sums[p * SongShape.BANDS + b] = sums[2 * p * SongShape.BANDS + b] + sums[(2 * p + 1) * SongShape.BANDS + b]
        }
        sums.fill(0.0, CAPACITY / 2 * SongShape.BANDS)
        points = CAPACITY / 2
        framesPerPoint *= 2
    }

    /** One byte per band and point, see [SongShape.bands]; null when nothing was added. */
    fun bands(): ByteArray? {
        if (points == 0) return null
        return ByteArray(points * SongShape.BANDS) { i ->
            val frames = if (i / SongShape.BANDS == points - 1) framesInLast else framesPerPoint
            val db = 10.0 * log10(sums[i] / frames + 1e-9)
            ((db - SongShape.FLOOR_DB) / -SongShape.FLOOR_DB * 255).roundToInt().coerceIn(0, 255).toByte()
        }
    }

    private companion object {
        const val CAPACITY = 2 * SongShape.MIN_POINTS
    }
}

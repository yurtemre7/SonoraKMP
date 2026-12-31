package de.yurtemre.sonora.shared.model

import kotlin.math.pow
import kotlin.math.sqrt

/**
 * How a song runs over time, from the background analysis (`song_shapes`, D-167): its [moments] in
 * order, and its level in [bands]: bass, mid and treble of each point as one byte each, 0 = [FLOOR_DB] or
 * less, 255 = full scale. The points are spread evenly over [lengthMs]. [bands] is null when the file could not be read.
 */
class SongShape(val moments: List<SongMoment>, val lengthMs: Long, val bands: ByteArray?) {
    val points: Int get() = (bands?.size ?: 0) / BANDS

    /**
     * The moments inside the part of the file a seek bar shows, [durationMs] from [clipStartMs], with positions counted
     * from its start. All are media time, so the playback speed does not matter.
     */
    fun momentsIn(clipStartMs: Long, durationMs: Long): List<SongMoment> {
        val start = clipStartMs.coerceAtLeast(0)
        return moments.mapNotNull { m -> m.copy(positionMs = m.positionMs - start).takeIf { it.positionMs in 0 until durationMs } }
    }

    /**
     * [count] bars for the part of the file a seek bar shows, null when there is nothing to draw. Heights are relative to
     * the loudest bar, so a quiet song fills the bar as much as a loud one.
     */
    fun waveform(clipStartMs: Long, durationMs: Long, count: Int): Waveform? {
        val b = bands ?: return null
        if (points == 0 || lengthMs <= 0 || durationMs <= 0 || count <= 0) return null
        val level = FloatArray(count)
        val bass = FloatArray(count)
        val start = clipStartMs.coerceAtLeast(0)
        for (i in 0 until count) {
            val from = (start + durationMs.toDouble() * i / count) / lengthMs * points
            val to = (start + durationMs.toDouble() * (i + 1) / count) / lengthMs * points
            val first = from.toInt()
            if (first >= points) continue // past the end of what was heard: silence
            var low = 0.0
            var all = 0.0
            val last = (to.toInt()).coerceIn(first + 1, points)
            for (p in first until last) {
                val l = power(b[p * BANDS])
                low += l
                all += l + power(b[p * BANDS + 1]) + power(b[p * BANDS + 2])
            }
            level[i] = sqrt(all / (last - first)).toFloat()
            bass[i] = sqrt(low / (last - first)).toFloat()
        }
        val top = level.max()
        if (top <= 0f) return null
        for (i in 0 until count) {
            level[i] /= top
            bass[i] /= top
        }
        return Waveform(level, bass)
    }

    private fun power(byte: Byte): Double {
        val v = byte.toInt() and 0xFF
        return if (v == 0) 0.0 else 10.0.pow((FLOOR_DB - FLOOR_DB * v / 255) / 10)
    }

    companion object {
        const val BANDS = 3
        const val MIN_POINTS = 400
        const val FLOOR_DB = -60.0

        /** The file could not be read: nothing to show, and no reason to try again before it changes. */
        val Unreadable = SongShape(emptyList(), 0, null)
    }
}

/** Bars of a waveform: the height of each and how much of it is bass, both 0..1. */
class Waveform(val level: FloatArray, val bass: FloatArray)

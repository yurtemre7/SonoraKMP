package de.yurtemre.sonora.shared.audio.loudness

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan

/** Outcome of a scan. [lufs] is -infinity when nothing passed the gates (silence, or shorter than 400 ms). */
data class R128Result(
    val lufs: Double,
    /** Linear sample peak over all channels (1.0 = full scale). */
    val samplePeak: Double,
    /** Blocks that passed both gates; the weight for album energy-mean. */
    val gatedBlocks: Int,
    /** Mean energy (linear, K-weighted) of the gated blocks; 0 when none. */
    val gatedEnergy: Double,
) {
    val hasLoudness: Boolean get() = lufs.isFinite()
}

/**
 * EBU R128 / ITU-R BS.1770-4 integrated loudness meter. Pure Kotlin, streaming: feed planar [FloatArray] channels
 * through [process] in any chunk sizes, then read [result]. Blocks are 400 ms with 75% overlap (100 ms step),
 * absolute gate -70 LUFS, relative gate -10 LU. A trailing partial block is ignored.
 *
 * [channelWeights] are per input channel; see [defaultWeights]. A weight of 0 excludes a channel (LFE) from loudness.
 */
class R128Meter(
    val sampleRate: Int,
    val channelCount: Int,
    private val channelWeights: DoubleArray = defaultWeights(channelCount),
) {
    init {
        require(sampleRate in 8_000..192_000) { "sampleRate $sampleRate outside 8000..192000" }
        require(channelCount >= 1) { "channelCount must be >= 1" }
        require(channelWeights.size == channelCount) { "need one weight per channel" }
    }

    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        var z1 = 0.0
        var z2 = 0.0
        fun next(x: Double): Double {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }
    }

    private val shelf = Array(channelCount) { shelfBiquad(sampleRate) }
    private val highPass = Array(channelCount) { highPassBiquad(sampleRate) }

    private val stepLen = maxOf(1, (sampleRate / 10.0 + 0.5).toInt())
    private val ring = DoubleArray(BLOCK_STEPS)
    private var stepPos = 0
    private var stepAcc = 0.0
    private var stepsDone = 0
    private var blockEnergies = DoubleArray(1024)
    private var blockCount = 0
    private var peak = 0.0

    /** Feed [count] frames from planar [channels] (one array per channel, each at least [count] long). */
    fun process(channels: Array<FloatArray>, count: Int = channels.firstOrNull()?.size ?: 0) {
        require(channels.size == channelCount) { "expected $channelCount channels, got ${channels.size}" }
        for (c in channels) require(c.size >= count) { "channel shorter than frame count" }
        for (i in 0 until count) {
            var e = 0.0
            for (c in 0 until channelCount) {
                val x = channels[c][i].toDouble()
                val ax = abs(x)
                if (ax > peak) peak = ax
                val y = highPass[c].next(shelf[c].next(x))
                e += channelWeights[c] * y * y
            }
            stepAcc += e
            if (++stepPos == stepLen) commitStep()
        }
    }

    private fun commitStep() {
        ring[stepsDone % BLOCK_STEPS] = stepAcc
        stepAcc = 0.0
        stepPos = 0
        stepsDone++
        if (stepsDone >= BLOCK_STEPS) {
            var sum = 0.0
            for (v in ring) sum += v
            if (blockCount == blockEnergies.size) blockEnergies = blockEnergies.copyOf(blockCount * 2)
            blockEnergies[blockCount++] = sum / (BLOCK_STEPS * stepLen)
        }
    }

    /** Integrated loudness of everything processed so far; non-destructive, may be called repeatedly. */
    fun result(): R128Result {
        var absSum = 0.0
        var absN = 0
        for (i in 0 until blockCount) {
            if (loudness(blockEnergies[i]) > ABSOLUTE_GATE_LUFS) {
                absSum += blockEnergies[i]
                absN++
            }
        }
        if (absN == 0) return R128Result(Double.NEGATIVE_INFINITY, peak, 0, 0.0)
        val relThreshold = loudness(absSum / absN) + RELATIVE_GATE_LU
        var sum = 0.0
        var n = 0
        for (i in 0 until blockCount) {
            val l = loudness(blockEnergies[i])
            if (l > ABSOLUTE_GATE_LUFS && l > relThreshold) {
                sum += blockEnergies[i]
                n++
            }
        }
        if (n == 0) return R128Result(Double.NEGATIVE_INFINITY, peak, 0, 0.0)
        val mean = sum / n
        return R128Result(loudness(mean), peak, n, mean)
    }

    companion object {
        const val ABSOLUTE_GATE_LUFS = -70.0
        const val RELATIVE_GATE_LU = -10.0

        /** ReplayGain 2.0 reference loudness. */
        const val REPLAYGAIN_TARGET_LUFS = -18.0
        private const val BLOCK_STEPS = 4
        private const val SURROUND = 1.41

        private fun loudness(energy: Double): Double =
            if (energy <= 0.0) Double.NEGATIVE_INFINITY else -0.691 + 10.0 * log10(energy)

        /** BS.1770 weights by channel count (L R C LFE Ls Rs ... order); LFE (index 3 of 6 or 8 channels) is ignored. */
        fun defaultWeights(channels: Int): DoubleArray = when (channels) {
            4 -> doubleArrayOf(1.0, 1.0, SURROUND, SURROUND)
            5 -> doubleArrayOf(1.0, 1.0, 1.0, SURROUND, SURROUND)
            6 -> doubleArrayOf(1.0, 1.0, 1.0, 0.0, SURROUND, SURROUND)
            8 -> doubleArrayOf(1.0, 1.0, 1.0, 0.0, SURROUND, SURROUND, SURROUND, SURROUND)
            else -> DoubleArray(channels) { 1.0 }
        }

        // Prototype parameters as published for BS.1770 (see libebur128); designed per rate via bilinear transform.
        private fun shelfBiquad(fs: Int): Biquad {
            val f0 = 1681.974450955533
            val gain = 3.999843853973347
            val q = 0.7071752369554196
            val k = tan(PI * f0 / fs)
            val vh = 10.0.pow(gain / 20.0)
            val vb = vh.pow(0.4996667741545416)
            val a0 = 1.0 + k / q + k * k
            return Biquad(
                (vh + vb * k / q + k * k) / a0,
                2.0 * (k * k - vh) / a0,
                (vh - vb * k / q + k * k) / a0,
                2.0 * (k * k - 1.0) / a0,
                (1.0 - k / q + k * k) / a0,
            )
        }

        private fun highPassBiquad(fs: Int): Biquad {
            val f0 = 38.13547087602444
            val q = 0.5003270373238773
            val k = tan(PI * f0 / fs)
            val a0 = 1.0 + k / q + k * k
            return Biquad(1.0, -2.0, 1.0, 2.0 * (k * k - 1.0) / a0, (1.0 - k / q + k * k) / a0)
        }

        /** Album loudness: energy mean of the tracks' gated energy weighted by gated block count; -infinity if none. */
        fun albumLufs(tracks: List<R128Result>): Double {
            var weighted = 0.0
            var blocks = 0L
            for (t in tracks) {
                if (t.gatedBlocks <= 0) continue
                weighted += t.gatedEnergy * t.gatedBlocks
                blocks += t.gatedBlocks
            }
            return if (blocks == 0L) Double.NEGATIVE_INFINITY else loudness(weighted / blocks)
        }

        /** Highest sample peak across [tracks] (album peak). */
        fun albumPeak(tracks: List<R128Result>): Double = tracks.maxOfOrNull { it.samplePeak } ?: 0.0

        /** Mean K-weighted energy (linear) that reads as [lufs]; the inverse of the meter's loudness formula. */
        fun energyOf(lufs: Double): Double = 10.0.pow((lufs + 0.691) / 10.0)

        /** ReplayGain 2.0 gain in dB (`-18 - lufs`), or null when loudness is unknown. */
        fun replayGainDb(lufs: Double): Double? =
            if (lufs.isFinite()) REPLAYGAIN_TARGET_LUFS - lufs else null
    }
}

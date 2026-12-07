package de.yurtemre.sonora.shared.audio.analysis

import de.yurtemre.sonora.shared.audio.spectrum.Fft
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/** Outcome of [TrackAnalyzer]: [bpm] is null without a clear pulse; [energy] is 0..1, null when nothing was fed. */
data class AnalysisResult(val bpm: Double?, val bpmConfidence: Double, val energy: Double?)

/**
 * Tempo and energy of one track, computed from the same decoded PCM the loudness meter reads (one decode pass).
 * Pure Kotlin and streaming: feed planar channels through [process] in any chunk sizes, then read [result].
 *
 * The audio is averaged to mono and decimated to about 22 kHz, cut into Hann-windowed 1024-sample frames every 512
 * samples and transformed with the visualizer's [Fft]. The positive change of the log-compressed spectrum from one
 * frame to the next (spectral flux) is the onset-strength envelope that [TempoEstimator] reads the tempo from. Energy
 * blends the RMS level, the mean spectral flux and the mean spectral centroid (brightness); see [result].
 */
class TrackAnalyzer(val sampleRate: Int, val channelCount: Int) {
    init {
        require(sampleRate in 8_000..192_000) { "sampleRate $sampleRate outside 8000..192000" }
        require(channelCount >= 1) { "channelCount must be >= 1" }
    }

    private val decim = max(1, (sampleRate / TARGET_RATE + 0.5).toInt())
    private val analysisRate = sampleRate.toDouble() / decim

    /** Onset-envelope frames per second. */
    val framesPerSecond: Double = analysisRate / HOP

    private val fft = Fft(FFT_SIZE)
    private val window = FloatArray(FFT_SIZE) { (0.5 - 0.5 * cos(2.0 * PI * it / FFT_SIZE)).toFloat() }
    private val ring = FloatArray(FFT_SIZE)
    private val re = FloatArray(FFT_SIZE)
    private val im = FloatArray(FFT_SIZE)
    private val prev = FloatArray(BINS)
    private var havePrev = false
    private var writePos = 0
    private var filled = 0
    private var sinceFrame = 0

    private var decimAcc = 0.0
    private var decimCount = 0
    private var sumSquares = 0.0
    private var samples = 0L

    private var env = FloatArray(4096)
    private var envCount = 0
    private var envSum = 0.0
    private val maxEnvFrames = (MAX_ENVELOPE_SECONDS * framesPerSecond).toInt()
    private var centroidSum = 0.0
    private var centroidFrames = 0

    /** Feed [count] frames from planar [channels] (one array per channel, each at least [count] long). */
    fun process(channels: Array<FloatArray>, count: Int = channels.firstOrNull()?.size ?: 0) {
        require(channels.size == channelCount) { "expected $channelCount channels, got ${channels.size}" }
        for (c in channels) require(c.size >= count) { "channel shorter than frame count" }
        val inv = 1.0 / channelCount
        for (i in 0 until count) {
            var m = 0.0
            for (c in 0 until channelCount) m += channels[c][i]
            decimAcc += m * inv
            if (++decimCount == decim) {
                push((decimAcc / decim).toFloat())
                decimAcc = 0.0
                decimCount = 0
            }
        }
    }

    private fun push(x: Float) {
        ring[writePos] = x
        writePos = (writePos + 1) % FFT_SIZE
        if (filled < FFT_SIZE) filled++
        sumSquares += x.toDouble() * x
        samples++
        sinceFrame++
        if (filled == FFT_SIZE && sinceFrame >= HOP) {
            sinceFrame = 0
            frame()
        }
    }

    private fun frame() {
        for (k in 0 until FFT_SIZE) {
            re[k] = ring[(writePos + k) % FFT_SIZE] * window[k]
            im[k] = 0f
        }
        fft.transform(re, im)
        var flux = 0.0
        var magSum = 0.0
        var weighted = 0.0
        for (b in 0 until BINS) {
            val mag = sqrt((re[b] * re[b] + im[b] * im[b]).toDouble()) / FFT_SIZE
            val c = ln(1.0 + COMPRESSION * mag).toFloat()
            if (havePrev) {
                val d = c - prev[b]
                if (d > 0f) flux += d
            }
            prev[b] = c
            magSum += mag
            weighted += mag * b
        }
        if (magSum > SILENT_MAGNITUDE) {
            centroidSum += weighted / magSum * analysisRate / FFT_SIZE
            centroidFrames++
        }
        if (havePrev && envCount < maxEnvFrames) {
            if (envCount == env.size) env = env.copyOf(envCount * 2)
            env[envCount++] = flux.toFloat()
            envSum += flux
        }
        havePrev = true
    }

    /** Result for everything fed so far; non-destructive. Silence is a real result (energy 0, no tempo). */
    fun result(): AnalysisResult {
        if (samples == 0L) return AnalysisResult(null, 0.0, null)
        val rmsDb = 10.0 * log10(max(sumSquares / samples, 1e-12))
        val loud = ((rmsDb - RMS_FLOOR_DB) / (RMS_CEIL_DB - RMS_FLOOR_DB)).coerceIn(0.0, 1.0)
        val meanFlux = if (envCount > 0) envSum / envCount else 0.0
        val flux = 1.0 - exp(-meanFlux / FLUX_SCALE)
        val centroidHz = if (centroidFrames > 0) centroidSum / centroidFrames else 0.0
        val bright = ((centroidHz - CENTROID_LOW_HZ) / (CENTROID_HIGH_HZ - CENTROID_LOW_HZ)).coerceIn(0.0, 1.0)
        val energy = (W_LOUD * loud + W_FLUX * flux + W_BRIGHT * bright).coerceIn(0.0, 1.0)
        val tempo = TempoEstimator.estimate(env, envCount, framesPerSecond)
        return AnalysisResult(tempo.bpm, tempo.confidence, energy)
    }

    companion object {
        const val FFT_SIZE = 1024
        const val HOP = 512
        private const val BINS = FFT_SIZE / 2
        private const val TARGET_RATE = 22_050.0

        /** Longer files are analysed over their first 20 minutes only (bounds memory and the autocorrelation). */
        private const val MAX_ENVELOPE_SECONDS = 20 * 60
        private const val COMPRESSION = 100.0
        private const val SILENT_MAGNITUDE = 1e-5

        private const val RMS_FLOOR_DB = -32.0
        private const val RMS_CEIL_DB = -8.0
        private const val FLUX_SCALE = 20.0
        private const val CENTROID_LOW_HZ = 500.0
        private const val CENTROID_HIGH_HZ = 4_000.0
        private const val W_LOUD = 0.40
        private const val W_FLUX = 0.35
        private const val W_BRIGHT = 0.25
    }
}

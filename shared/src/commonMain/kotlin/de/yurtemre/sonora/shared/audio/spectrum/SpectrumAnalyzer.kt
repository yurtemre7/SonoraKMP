package de.yurtemre.sonora.shared.audio.spectrum

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Real-time spectrum analysis for the Now Playing visualizer (see D-100 in docs/SPEC.md). Mono samples go in through
 * [feed]; every [hop] samples a Hann-windowed [fftSize] FFT is taken, its power is summed into [bandCount]
 * log-spaced bands between [minHz] and [maxHz], converted to dBFS (with a pink-ish [tiltDbPerOctave] around 1 kHz so
 * the highs are not always flat), mapped to 0..1 over [floorDb]..0 dBFS and smoothed with a fast attack and a slower
 * release. Pure and allocation free after construction, so it can run on an audio thread; not thread safe.
 *
 * Levels: a full-scale sine at 1 kHz reads about 1.0 in its band (tilt is 0 dB there), digital silence reads exactly 0.
 */
class SpectrumAnalyzer(
    val sampleRate: Int,
    val fftSize: Int = DEFAULT_FFT_SIZE,
    val bandCount: Int = DEFAULT_BANDS,
    val minHz: Float = DEFAULT_MIN_HZ,
    val maxHz: Float = DEFAULT_MAX_HZ,
    val hop: Int = defaultHop(sampleRate, fftSize),
    private val floorDb: Float = -66f,
    private val tiltDbPerOctave: Float = 3f,
    attackMs: Float = 25f,
    releaseMs: Float = 220f,
) {
    init {
        require(sampleRate > 0 && bandCount > 0 && hop > 0 && minHz > 0f && maxHz > minHz)
    }

    private val fft = Fft(fftSize)
    private val window = FloatArray(fftSize) { (0.5 - 0.5 * cos(2.0 * PI * it / fftSize)).toFloat() }
    private val ring = FloatArray(fftSize)
    private val re = FloatArray(fftSize)
    private val im = FloatArray(fftSize)
    private var writePos = 0
    private var filled = 0
    private var sinceFrame = 0

    private val binHz = sampleRate.toDouble() / fftSize
    private val binLo = IntArray(bandCount)
    private val binHi = IntArray(bandCount) // empty band (above Nyquist) when hi < lo
    private val tiltDb = FloatArray(bandCount)
    private val attackCoef = coef(attackMs)
    private val releaseCoef = coef(releaseMs)

    /** The latest smoothed band levels, 0..1, low to high frequency. Valid after [feed] returned true; do not keep it. */
    val bands = FloatArray(bandCount)

    init {
        val ratio = (maxHz / minHz).toDouble()
        val lastBin = fftSize / 2 - 1
        for (b in 0 until bandCount) {
            val lo = minHz * ratio.pow(b.toDouble() / bandCount)
            val hi = minHz * ratio.pow((b + 1).toDouble() / bandCount)
            val center = sqrt(lo * hi)
            var kLo = ceil(lo / binHz).toInt()
            var kHi = ceil(hi / binHz).toInt() - 1
            if (kHi < kLo) { // narrower than one bin (low end): borrow the nearest bin
                kLo = (center / binHz).roundToInt()
                kHi = kLo
            }
            kLo = kLo.coerceAtLeast(1)
            binLo[b] = kLo
            binHi[b] = kHi.coerceAtMost(lastBin)
            tiltDb[b] = (tiltDbPerOctave * ln(center / 1000.0) / LN2).toFloat()
        }
    }

    /** Index of the band that contains [hz], or -1 when it is outside [minHz]..[maxHz]. */
    fun bandIndexOf(hz: Float): Int {
        if (hz < minHz || hz >= maxHz) return -1
        val position = ln((hz / minHz).toDouble()) / ln((maxHz / minHz).toDouble())
        return (position * bandCount).toInt().coerceIn(0, bandCount - 1)
    }

    /** Clears the sample window and the smoothing (after a seek or a stream change). */
    fun reset() {
        ring.fill(0f)
        bands.fill(0f)
        writePos = 0
        filled = 0
        sinceFrame = 0
    }

    /** Adds one mono sample. Returns true when a new frame was computed into [bands]. */
    fun feed(sample: Float): Boolean {
        ring[writePos] = sample
        writePos++
        if (writePos == fftSize) writePos = 0
        if (filled < fftSize) filled++
        sinceFrame++
        if (sinceFrame < hop || filled < fftSize) return false
        sinceFrame = 0
        compute()
        return true
    }

    private fun compute() {
        // writePos is the oldest sample; the window runs oldest -> newest.
        var idx = writePos
        for (i in 0 until fftSize) {
            re[i] = ring[idx] * window[i]
            im[i] = 0f
            idx++
            if (idx == fftSize) idx = 0
        }
        fft.transform(re, im)
        val scale = 4f / fftSize // a full-scale sine has |X| = N/4 at its peak bin with a Hann window
        for (b in 0 until bandCount) {
            var power = 0f
            for (k in binLo[b]..binHi[b]) power += re[k] * re[k] + im[k] * im[k]
            val target = if (power <= 0f) 0f else {
                val db = 20f * log10(sqrt(power) * scale) + tiltDb[b]
                ((db - floorDb) / -floorDb).coerceIn(0f, 1f)
            }
            val prev = bands[b]
            val next = prev + (target - prev) * if (target > prev) attackCoef else releaseCoef
            bands[b] = if (next < SNAP_TO_ZERO) 0f else next
        }
    }

    private fun coef(ms: Float): Float = (1.0 - exp(-(hop * 1000.0 / sampleRate) / ms)).toFloat()

    companion object {
        const val DEFAULT_FFT_SIZE = 2048
        const val DEFAULT_BANDS = 32
        const val DEFAULT_MIN_HZ = 40f
        const val DEFAULT_MAX_HZ = 16_000f
        private const val SNAP_TO_ZERO = 0.004f
        private val LN2 = ln(2.0)

        /**
         * Largest power of two not above sampleRate/30, capped at [fftSize]: 44.1/48 kHz hop 1024 (about 43-47 fps),
         * 96 kHz hop 2048 (47 fps), 22.05 kHz hop 512. Between about 30 and 60 frames per second up to 96 kHz.
         */
        fun defaultHop(sampleRate: Int, fftSize: Int = DEFAULT_FFT_SIZE): Int {
            var h = 64
            while (h * 2 <= sampleRate / 30 && h * 2 <= fftSize) h *= 2
            return h
        }
    }
}

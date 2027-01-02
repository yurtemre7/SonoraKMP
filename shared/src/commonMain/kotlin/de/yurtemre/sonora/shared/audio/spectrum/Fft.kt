package de.yurtemre.sonora.shared.audio.spectrum

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * In-place iterative radix-2 complex FFT of a fixed power-of-two [size]. Tables are built once; [transform] never
 * allocates, so it is safe on an audio thread. Not thread safe (one instance per analyzer).
 */
class Fft(val size: Int) {
    private val cosTable: FloatArray
    private val sinTable: FloatArray
    private val reversed: IntArray

    init {
        require(size >= 2 && size and (size - 1) == 0) { "FFT size must be a power of two, was $size" }
        cosTable = FloatArray(size / 2) { cos(2.0 * PI * it / size).toFloat() }
        sinTable = FloatArray(size / 2) { -sin(2.0 * PI * it / size).toFloat() }
        val bits = 31 - size.countLeadingZeroBits()
        reversed = IntArray(size) { i ->
            var r = 0
            var v = i
            repeat(bits) { r = (r shl 1) or (v and 1); v = v shr 1 }
            r
        }
    }

    /** Forward transform of [re] + i*[im] (both at least [size] long), result written back into the same arrays. */
    fun transform(re: FloatArray, im: FloatArray) {
        require(re.size >= size && im.size >= size)
        for (i in 0 until size) {
            val j = reversed[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= size) {
            val half = len / 2
            val step = size / len
            var start = 0
            while (start < size) {
                var k = 0
                for (j in start until start + half) {
                    val wr = cosTable[k]
                    val wi = sinTable[k]
                    val xr = re[j + half] * wr - im[j + half] * wi
                    val xi = re[j + half] * wi + im[j + half] * wr
                    re[j + half] = re[j] - xr
                    im[j + half] = im[j] - xi
                    re[j] += xr
                    im[j] += xi
                    k += step
                }
                start += len
            }
            len *= 2
        }
    }
}

/**
 * Spectrum of [size] real samples, a power of two: half the work of an [Fft] of that size. The even samples become the real
 * and the odd ones the imaginary part of a transform of half the size, and the two are taken apart again afterwards.
 */
class RealFft(val size: Int) {
    private val bins = size / 2
    private val half = Fft(bins)
    private val zr = FloatArray(bins)
    private val zi = FloatArray(bins)
    private val cosTable = FloatArray(bins) { cos(2.0 * PI * it / size).toFloat() }
    private val sinTable = FloatArray(bins) { -sin(2.0 * PI * it / size).toFloat() }

    /** Writes bins 0 until [size] / 2 of [x] to [re] and [im]; [x] is left as it is. */
    fun transform(x: FloatArray, re: FloatArray, im: FloatArray) {
        require(x.size >= size && re.size >= bins && im.size >= bins)
        for (i in 0 until bins) {
            zr[i] = x[2 * i]
            zi[i] = x[2 * i + 1]
        }
        half.transform(zr, zi)
        for (k in 0 until bins) {
            val m = (bins - k) and (bins - 1)
            val evenRe = (zr[k] + zr[m]) * 0.5f
            val evenIm = (zi[k] - zi[m]) * 0.5f
            val oddRe = (zi[k] + zi[m]) * 0.5f
            val oddIm = (zr[m] - zr[k]) * 0.5f
            re[k] = evenRe + cosTable[k] * oddRe - sinTable[k] * oddIm
            im[k] = evenIm + cosTable[k] * oddIm + sinTable[k] * oddRe
        }
    }
}

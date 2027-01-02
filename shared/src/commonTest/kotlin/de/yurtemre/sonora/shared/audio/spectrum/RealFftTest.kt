package de.yurtemre.sonora.shared.audio.spectrum

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class RealFftTest {
    @Test fun givesTheSameSpectrumAsTheFullTransform() {
        for (size in intArrayOf(4, 1024)) {
            val random = Random(size)
            val x = FloatArray(size) { random.nextFloat() * 2 - 1 }
            val re = x.copyOf()
            val im = FloatArray(size)
            Fft(size).transform(re, im)
            val halfRe = FloatArray(size / 2)
            val halfIm = FloatArray(size / 2)
            RealFft(size).transform(x, halfRe, halfIm)
            for (k in 0 until size / 2) {
                assertEquals(re[k], halfRe[k], 1e-4f, "re $k of $size")
                assertEquals(im[k], halfIm[k], 1e-4f, "im $k of $size")
            }
        }
    }
}

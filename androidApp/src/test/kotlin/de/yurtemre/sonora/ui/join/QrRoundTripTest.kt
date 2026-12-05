package de.yurtemre.sonora.ui.join

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Encodes a join link to a QR matrix and reads it back from a fake camera luminance plane. */
class QrRoundTripTest {
    private fun luma(text: String, scale: Int, stride: Int): Triple<ByteArray, Int, Int> {
        val m = checkNotNull(encodeQr(text))
        val quiet = 4
        val w = (m.width + 2 * quiet) * scale
        val h = (m.height + 2 * quiet) * scale
        val out = ByteArray(stride * h) { 0xFF.toByte() }
        for (y in 0 until m.height) for (x in 0 until m.width) {
            if (!m[x, y]) continue
            for (dy in 0 until scale) for (dx in 0 until scale) {
                out[((y + quiet) * scale + dy) * stride + (x + quiet) * scale + dx] = 0
            }
        }
        return Triple(out, w, h)
    }

    @Test
    fun decodesEncodedLinkWithPaddedRows() {
        val link = JoinLink.Jam("192.168.178.23", 51234, "042917")
        val (bytes, w, h) = luma(link.toUri(), scale = 6, stride = 0 + 6 * 70)
        val text = QrDecoder().decode(bytes, 6 * 70, w, h)
        assertEquals(link.toUri(), text)
        assertEquals(link, JoinLink.parse(checkNotNull(text)))
    }

    @Test
    fun blankFrameHasNoCode() {
        assertNull(QrDecoder().decode(ByteArray(100 * 100) { 0x80.toByte() }, 100, 100, 100))
    }

    @Test
    fun shortBufferIsIgnored() {
        assertNull(QrDecoder().decode(ByteArray(10), 100, 100, 100))
    }

    @Test
    fun linkFitsASmallQr() {
        val m = assertNotNull(encodeQr(JoinLink.DeviceSync("255.255.255.254", 65535, "999999").toUri()))
        assert(m.width <= 41)
    }
}

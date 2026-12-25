package de.yurtemre.sonora.shared.audio

import de.yurtemre.sonora.shared.audio.replaygain.ByteArraySource
import de.yurtemre.sonora.shared.audio.replaygain.ByteSource
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Mp3DurationTest {
    @Test fun exactDurationFromFrames() { vbrWithoutXingHeaderIsMeasuredFrameByFrame(); cbrFramesBehindId3v2AndId3v1(); garbageIsNull() }

    private fun vbrWithoutXingHeaderIsMeasuredFrameByFrame() {
        val bytes = javaClass.getResourceAsStream("/mp3/vbr_noxing.mp3")!!.use { it.readBytes() }
        val ms = Mp3Duration.measureMs(ByteArraySource(bytes))!!
        assertTrue(abs(ms - 180_000) <= 100, "measured $ms ms")
    }

    private fun cbrFramesBehindId3v2AndId3v1() {
        // MPEG1 layer III, 128 kbps, 44.1 kHz, no padding: 417-byte frames of 1152 samples.
        val frame = ByteArray(417).also { it[0] = 0xFF.toByte(); it[1] = 0xFB.toByte(); it[2] = 0x90.toByte(); it[3] = 0x44 }
        val id3 = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0, 0, 0, 0, 20) + ByteArray(20)
        val tag = "TAG".encodeToByteArray() + ByteArray(125)
        val frames = 383 // 383 * 1152 / 44100 = 10.005 s
        val data = id3 + (0 until frames).fold(ByteArray(0)) { acc, _ -> acc + frame } + tag
        assertEquals(frames * 1152L * 1000 / 44100, Mp3Duration.measureMs(ByteArraySource(data)))
    }

    private fun garbageIsNull() {
        assertNull(Mp3Duration.measureMs(ByteArraySource(Random(7).nextBytes(50_000))))
        assertNull(Mp3Duration.measureMs(ByteArraySource(ByteArray(0))))
    }

    /** 128 kbps frames as above, [frames] of them, with a frame count in the first when [xing]. */
    private fun cbr(frames: Int, id3: Int, xing: Boolean): ByteArray {
        val body = ByteArray(417 * frames)
        repeat(frames) { i -> byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x44).copyInto(body, i * 417) }
        if (xing) {
            "Xing".encodeToByteArray().copyInto(body, 36)
            body[43] = 1
            for (b in 0..3) body[44 + b] = (frames shr (24 - 8 * b)).toByte()
        }
        val size = ByteArray(4) { (id3 shr (21 - 7 * it) and 0x7F).toByte() }
        return "ID3".encodeToByteArray() + byteArrayOf(3, 0, 0) + size + ByteArray(id3) + body
    }

    private class Counting(private val bytes: ByteArray) : ByteSource {
        var read = 0L
        override val length = bytes.size.toLong()
        override fun read(offset: Long, count: Int): ByteArray? = ByteArraySource(bytes).read(offset, count)?.also { read += it.size }
    }

    @Test fun aFrameCountInTheHeaderNeedsFewReads() {
        for (id3 in listOf(2_000, 500_000)) {
            val source = Counting(cbr(19_000, id3, xing = true))
            assertEquals(19_000 * 1152L * 1000 / 44100, Mp3Duration.measureMs(source))
            assertTrue(source.read <= 32 * 1024, "${source.read} bytes read")
        }
        // Without it every frame counts, but nothing is read much more than once.
        val source = Counting(cbr(19_000, 2_000, xing = false))
        assertEquals(19_000 * 1152L * 1000 / 44100, Mp3Duration.measureMs(source))
        assertTrue(source.read <= source.length * 11 / 10, "${source.read} of ${source.length} bytes read")
    }

    /** The result must not depend on where a window ends: small first reads against 256 KB each time. */
    @Test fun damagedFilesMeasureTheSameHoweverTheyAreRead() {
        val random = Random(42)
        repeat(300) { round ->
            var data = cbr(random.nextInt(4, 900), random.nextInt(0, 9_000), xing = random.nextInt(4) == 0)
            repeat(random.nextInt(0, 6)) {
                val at = random.nextInt(data.size)
                val junk = random.nextBytes(random.nextInt(1, 6_000))
                data = if (random.nextBoolean()) data.copyOfRange(0, at) + junk + data.copyOfRange(at, data.size)
                else data.copyOf().also { junk.copyInto(it, at, 0, minOf(junk.size, it.size - at)) }
            }
            if (random.nextBoolean()) data += "TAG".encodeToByteArray() + ByteArray(125)
            assertEquals(Mp3Duration.measureMs(ByteArraySource(data), Mp3Duration.MAX_CHUNK), Mp3Duration.measureMs(ByteArraySource(data)), "round $round")
        }
    }
}

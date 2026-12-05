package de.yurtemre.sonora.playback.extractor

import android.app.Application
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.PositionHolder
import androidx.media3.test.utils.FakeExtractorInput
import androidx.media3.test.utils.FakeExtractorOutput
import androidx.media3.test.utils.FakeTrackOutput
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AiffExtractorTest {
    private fun be(v: Long, n: Int) = ByteArray(n) { ((v shr (8 * (n - 1 - it))) and 0xFF).toByte() }

    /** 80-bit extended encoding of an integer sample rate. */
    private fun extended(rate: Int): ByteArray {
        val shift = java.lang.Long.numberOfLeadingZeros(rate.toLong())
        val mant = rate.toLong() shl shift // normalised: top bit set
        val exp = 16383 + 63 - shift
        return be(exp.toLong(), 2) + be(mant, 8)
    }

    private fun chunk(id: String, body: ByteArray): ByteArray {
        val pad = if (body.size % 2 == 1) byteArrayOf(0) else ByteArray(0)
        return id.toByteArray() + be(body.size.toLong(), 4) + body + pad
    }

    private fun comm(channels: Int, frames: Int, bits: Int, rate: Int, compression: String? = null): ByteArray {
        val base = be(channels.toLong(), 2) + be(frames.toLong(), 4) + be(bits.toLong(), 2) + extended(rate)
        return chunk("COMM", if (compression == null) base else base + compression.toByteArray() + byteArrayOf(0, 0))
    }

    private fun ssnd(pcm: ByteArray) = chunk("SSND", be(0, 4) + be(0, 4) + pcm)

    private fun file(type: String, vararg chunks: ByteArray): ByteArray {
        val body = ByteArrayOutputStream().apply { write(type.toByteArray()); chunks.forEach { write(it) } }.toByteArray()
        return "FORM".toByteArray() + be(body.size.toLong(), 4) + body
    }

    private class Result(val out: FakeExtractorOutput, val track: FakeTrackOutput) {
        val pcm: ByteArray get() = ByteArrayOutputStream().also { o -> (0 until track.sampleCount).forEach { o.write(track.getSampleData(it)) } }.toByteArray()
    }

    private fun extract(data: ByteArray): Result {
        val input = FakeExtractorInput.Builder().setData(data).build()
        val ex = AiffExtractor()
        assertTrue(ex.sniff(input))
        input.resetPeekPosition()
        val out = FakeExtractorOutput()
        ex.init(out)
        val holder = PositionHolder()
        while (true) {
            when (ex.read(input, holder)) {
                Extractor.RESULT_END_OF_INPUT -> break
                Extractor.RESULT_SEEK -> input.setPosition(holder.position.toInt())
            }
        }
        return Result(out, out.trackOutputs.get(0) as FakeTrackOutput)
    }

    @Test fun extendedFloat() {
        for (r in intArrayOf(8000, 11025, 22050, 44100, 48000, 88200, 96000, 176400, 192000)) {
            assertEquals(r.toDouble(), AiffParsing.parseExtended(extended(r), 0))
        }
        // 44100 as written by real encoders: 400E AC44 0000 0000 0000
        val real = byteArrayOf(0x40, 0x0E, 0xAC.toByte(), 0x44, 0, 0, 0, 0, 0, 0)
        assertEquals(44100.0, AiffParsing.parseExtended(real, 0))
        assertEquals(0.0, AiffParsing.parseExtended(ByteArray(10), 0))
    }

    @Test fun sniffRejectsOthers() {
        val ex = AiffExtractor()
        assertFalse(ex.sniff(FakeExtractorInput.Builder().setData(("RIFF" + "....WAVE").toByteArray()).build()))
        assertTrue(ex.sniff(FakeExtractorInput.Builder().setData(file("AIFC", comm(1, 0, 16, 44100, "NONE"))).build()))
    }

    @Test fun bigEndian16Stereo() {
        val pcm = ByteArray(4 * 100) { (it * 7).toByte() }
        val r = extract(file("AIFF", comm(2, 100, 16, 44100), ssnd(pcm)))
        val f = r.track.lastFormat!!
        assertEquals(C.ENCODING_PCM_16BIT_BIG_ENDIAN, f.pcmEncoding)
        assertEquals(2, f.channelCount)
        assertEquals(44100, f.sampleRate)
        assertContentEquals(pcm, r.pcm)
        assertEquals(100L * 1_000_000 / 44100, r.out.seekMap!!.durationUs)
    }

    @Test fun depths() {
        mapOf(24 to C.ENCODING_PCM_24BIT_BIG_ENDIAN, 32 to C.ENCODING_PCM_32BIT_BIG_ENDIAN).forEach { (bits, enc) ->
            val pcm = ByteArray(bits / 8 * 10) { it.toByte() }
            val r = extract(file("AIFF", comm(1, 10, bits, 48000), ssnd(pcm)))
            assertEquals(enc, r.track.lastFormat!!.pcmEncoding)
            assertContentEquals(pcm, r.pcm)
        }
    }

    @Test fun eightBitBecomesUnsigned() {
        val r = extract(file("AIFF", comm(1, 3, 8, 8000), ssnd(byteArrayOf(0, 127, -128))))
        assertEquals(C.ENCODING_PCM_8BIT, r.track.lastFormat!!.pcmEncoding)
        assertContentEquals(byteArrayOf(-128, -1, 0), r.pcm)
    }

    @Test fun aifcSowtIsLittleEndian() {
        val r = extract(file("AIFC", comm(1, 4, 16, 44100, "sowt"), ssnd(ByteArray(8))))
        assertEquals(C.ENCODING_PCM_16BIT, r.track.lastFormat!!.pcmEncoding)
        val n = extract(file("AIFC", comm(1, 4, 16, 44100, "NONE"), ssnd(ByteArray(8))))
        assertEquals(C.ENCODING_PCM_16BIT_BIG_ENDIAN, n.track.lastFormat!!.pcmEncoding)
    }

    @Test fun compressedAifcRejected() {
        assertFailsWith<ParserException> { extract(file("AIFC", comm(1, 4, 16, 44100, "ima4"), ssnd(ByteArray(8)))) }
    }

    @Test fun skipsUnknownChunksAndHandlesSsndBeforeComm() {
        val pcm = ByteArray(40) { it.toByte() }
        val r = extract(file("AIFF", chunk("NAME", "odd".toByteArray()), ssnd(pcm), comm(1, 20, 16, 22050)))
        assertEquals(22050, r.track.lastFormat!!.sampleRate)
        assertContentEquals(pcm, r.pcm)
    }

    @Test fun seekMapIsFrameAligned() {
        val data = file("AIFF", comm(2, 48000, 16, 48000), ssnd(ByteArray(48000 * 4)))
        val r = extract(data)
        val map = r.out.seekMap!!
        assertTrue(map.isSeekable)
        assertEquals(1_000_000L, map.durationUs)
        val start = map.getSeekPoints(0).first.position
        val half = map.getSeekPoints(500_000).first
        assertEquals(500_000L, half.timeUs)
        assertEquals(start + 24000L * 4, half.position)
        assertEquals(start + 48000L * 4, map.getSeekPoints(5_000_000).first.position) // clamped to the end
    }
}

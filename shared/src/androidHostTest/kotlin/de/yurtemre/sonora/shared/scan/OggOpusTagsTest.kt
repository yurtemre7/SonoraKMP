package de.yurtemre.sonora.shared.scan

import de.yurtemre.sonora.shared.library.TagEdit
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** D-121: our own Ogg Opus comment reader and writer (jaudiotagger has no Opus support). */
class OggOpusTagsTest {
    private val dir: File = Files.createTempDirectory("opustags").toFile()

    @AfterTest fun cleanup() { dir.deleteRecursively() }

    /** The ffmpeg/libopus fixture (title "Sine"), as a fresh copy. */
    private fun fixture(name: String = "tone.opus"): File {
        val f = File(dir, name)
        javaClass.getResourceAsStream("/tags/tone.opus")!!.use { i -> f.outputStream().use { i.copyTo(it) } }
        return f
    }

    private fun pages(f: File) = f.inputStream().buffered().use { OggOpusTags.pages(it) }

    /** Everything after the comment header: the audio pages' lacing, bodies, granules and flags. */
    private fun audio(f: File): List<String> {
        val all = pages(f)
        var packets = 0
        var firstAudio = 0
        for ((i, p) in all.withIndex()) {
            if (packets >= 2) { firstAudio = i; break }
            packets += p.lacing.count { it < 255 }
        }
        return all.drop(firstAudio).map { p ->
            "${p.headerType}/${p.granule}/${p.serial}/${p.lacing.joinToString(",")}/${p.body.contentHashCode()}/${p.body.size}"
        }
    }

    private fun assertWellFormed(f: File) {
        val all = pages(f)
        assertTrue(all.isNotEmpty())
        all.forEachIndexed { i, p ->
            assertTrue(p.crcValid(), "CRC of page $i")
            assertEquals(i, p.sequence, "sequence of page $i")
        }
        assertTrue(all.first().beginsStream)
        assertEquals(1, all.first().lacing.size) // OpusHead alone
        assertTrue(!all[1].continued) // OpusTags starts its own page
    }

    @Test fun readsTheFixture() {
        val f = fixture()
        assertWellFormed(f)
        val c = OggOpusTags.read(f)
        assertEquals("Sine", c.first("title"))
        assertEquals("Sine", TagWriter.read(f, de.yurtemre.sonora.shared.fileops.AudioContainer.OggOpus, "x").title)
    }

    @Test fun tagReaderGivesTheGenreAndABitrateWithoutTheCover() {
        val f = fixture()
        val plain = TagReader.read(f, withPicture = false)
        OggOpusTags.rewrite(f) {
            it.set("City pop", "GENRE")
            it.set(OggOpusTags.encodePicture(OggOpusTags.pictureBlock(ByteArray(500_000), "image/jpeg")), OggOpusTags.PICTURE_KEY)
        }
        val tagged = TagReader.read(f, withPicture = false)
        assertEquals("City pop", tagged.genre)
        assertEquals(48_000, tagged.sampleRate)
        assertTrue(plain.bitrate!! in 1..200, "bitrate ${plain.bitrate}")
        // Page headers of the longer comment may add a little; the cover itself must not count as sound.
        assertTrue(tagged.bitrate!! in plain.bitrate!!..plain.bitrate!! + 40, "bitrate ${plain.bitrate} became ${tagged.bitrate}")
    }

    @Test fun roundTripKeepsAudioAndUnknownComments() {
        val f = fixture()
        val before = audio(f)
        val unknownBefore = OggOpusTags.read(f).values("ENCODER")
        val base = TagWriter.read(f, de.yurtemre.sonora.shared.fileops.AudioContainer.OggOpus, "x")
        val edit = base.copy(
            title = "deathmetal", artist = "panchiko", album = "D>E>A>T>H>M>E>T>A>L", albumArtist = "panchiko", genre = "Rock",
            year = "2016", track = "3", disc = "1", lyrics = "line one\nline two ✓",
        )
        TagWriter.write(f, de.yurtemre.sonora.shared.fileops.AudioContainer.OggOpus, edit, base)
        assertWellFormed(f)
        assertEquals(before, audio(f), "audio pages must be byte-identical")
        val back = TagWriter.read(f, de.yurtemre.sonora.shared.fileops.AudioContainer.OggOpus, "x")
        assertEquals(edit.normalized(), back)
        val c = OggOpusTags.read(f)
        assertEquals(unknownBefore, c.values("ENCODER"))
        assertEquals("2016", c.first("DATE"))
        assertEquals("3", c.first("TRACKNUMBER"))
        // Clearing a field removes it.
        TagWriter.write(f, de.yurtemre.sonora.shared.fileops.AudioContainer.OggOpus, back.copy(genre = "", lyrics = ""), back)
        val cleared = OggOpusTags.read(f)
        assertNull(cleared.first("GENRE"))
        assertNull(cleared.first("LYRICS"))
        assertEquals(before, audio(f))
    }

    @Test fun onlyChangedFieldsAreTouched() {
        val f = fixture()
        OggOpusTags.rewrite(f) { it.add("DATE", "2019-05-03"); it.add("UNSYNCEDLYRICS", "kept") }
        val base = TagWriter.read(f, de.yurtemre.sonora.shared.fileops.AudioContainer.OggOpus, "x")
        assertEquals("2019", base.year)
        TagWriter.write(f, de.yurtemre.sonora.shared.fileops.AudioContainer.OggOpus, base.copy(title = "New"), base)
        val c = OggOpusTags.read(f)
        assertEquals("2019-05-03", c.first("DATE")) // the full date stays
        assertEquals("kept", c.first("UNSYNCEDLYRICS"))
        assertEquals("New", c.first("TITLE"))
    }

    @Test fun coverArtRoundTrip() {
        val f = fixture()
        val before = audio(f)
        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(3000) { (it % 251).toByte() }
        val base = TagWriter.read(f, de.yurtemre.sonora.shared.fileops.AudioContainer.OggOpus, "x")
        TagWriter.write(f, de.yurtemre.sonora.shared.fileops.AudioContainer.OggOpus, base, base, cover = png)
        assertWellFormed(f)
        assertContentEquals(png, OggOpusTags.picture(OggOpusTags.read(f)))
        assertContentEquals(png, OggPictureReader.read(f)) // the scanner's reader sees it too
        assertEquals(before, audio(f))
        // A new cover replaces the old one.
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()) + ByteArray(500) { 1 }
        TagWriter.write(f, de.yurtemre.sonora.shared.fileops.AudioContainer.OggOpus, base, base, cover = jpeg)
        assertEquals(1, OggOpusTags.read(f).values(OggOpusTags.PICTURE_KEY).size)
        assertContentEquals(jpeg, OggOpusTags.picture(OggOpusTags.read(f)))
    }

    @Test fun largeCommentBlocksSpanSeveralPagesAndShrinkBack() {
        val f = fixture()
        val before = audio(f)
        val startPages = pages(f).size
        val big = "x".repeat(300_000) // ~5 pages of 65025 bytes
        val base = TagWriter.read(f, de.yurtemre.sonora.shared.fileops.AudioContainer.OggOpus, "x")
        TagWriter.write(f, de.yurtemre.sonora.shared.fileops.AudioContainer.OggOpus, base.copy(lyrics = big), base)
        assertWellFormed(f)
        assertTrue(pages(f).size >= startPages + 4, "comment header spans several pages")
        assertEquals(big, TagWriter.read(f, de.yurtemre.sonora.shared.fileops.AudioContainer.OggOpus, "x").lyrics)
        assertEquals(before, audio(f))
        // Smaller again: page count and sequence numbers follow.
        val grown = TagWriter.read(f, de.yurtemre.sonora.shared.fileops.AudioContainer.OggOpus, "x")
        TagWriter.write(f, de.yurtemre.sonora.shared.fileops.AudioContainer.OggOpus, grown.copy(lyrics = "short"), grown)
        assertWellFormed(f)
        assertEquals(startPages, pages(f).size)
        assertEquals(before, audio(f))
    }

    @Test fun packetsOfExactlyNTimes255BytesEndWithAZeroSegment() {
        for (size in listOf(255, 255 * 255, 255 * 255 + 1, 65025 * 2)) {
            val pages = OggOpusTags.paginate(ByteArray(size), serial = 7, firstSequence = 1)
            val lacing = pages.flatMap { it.lacing.toList() }
            assertEquals(size, lacing.sum())
            assertTrue(lacing.last() < 255)
            assertTrue(pages.all { it.lacing.size <= 255 })
            assertTrue(pages.drop(1).all { it.continued } && !pages.first().continued)
        }
    }

    /** A minimal valid Ogg Opus stream built here: OpusHead, OpusTags, and silent 1-byte TOC packets. */
    private fun synthetic(): ByteArray {
        val serial = 0x1234
        val head = "OpusHead".encodeToByteArray() + byteArrayOf(1, 1, 0x38, 1, 0x80.toByte(), 0xBB.toByte(), 0, 0, 0, 0, 0)
        val tags = VorbisComments.parse("OpusTags".encodeToByteArray() + byteArrayOf(4, 0, 0, 0) + "test".encodeToByteArray() + byteArrayOf(0, 0, 0, 0), 8)
        tags.add("TITLE", "Silence")
        tags.add("X-CUSTOM", "keep me")
        val out = ByteArrayOutputStream()
        out.write(OggPage(0x02, 0, serial, 0, intArrayOf(head.size), head).encode())
        OggOpusTags.paginate(tags.encode("OpusTags".encodeToByteArray()), serial, 1).forEach { out.write(it.encode()) }
        // Three audio pages of ten 20 ms silent frames (TOC 0xF8: CELT FB 20 ms, code 0), the last one ends the stream.
        for (i in 0 until 3) {
            val body = ByteArray(10) { 0xF8.toByte() }
            out.write(OggPage(if (i == 2) 0x04 else 0, 312L + 9600L * (i + 1), serial, 2 + i, IntArray(10) { 1 }, body).encode())
        }
        return out.toByteArray()
    }

    @Test fun syntheticStreamRoundTrip() {
        val f = File(dir, "s.ogg").apply { writeBytes(synthetic()) }
        assertWellFormed(f)
        val before = audio(f)
        val c = OggOpusTags.read(f)
        assertEquals("Silence", c.first("TITLE"))
        val base = TagWriter.fromComments(c, "x")
        TagWriter.write(f, de.yurtemre.sonora.shared.fileops.AudioContainer.OggOpus, base.copy(artist = "Nobody"), base)
        assertWellFormed(f)
        assertEquals(before, audio(f))
        val after = OggOpusTags.read(f)
        assertEquals("keep me", after.first("X-CUSTOM"))
        assertEquals("Nobody", after.first("ARTIST"))
        assertEquals(4, pages(f).last().headerType) // end of stream flag kept
    }

    @Test fun refusesWhatItCannotRewriteSafely() {
        // Not Opus.
        val vorbis = File(dir, "v.ogg").apply { this@OggOpusTagsTest.javaClass.getResourceAsStream("/tags/tone.ogg")!!.use { i -> outputStream().use { i.copyTo(it) } } }
        assertFailsWith<OggOpusException> { OggOpusTags.read(vorbis) }
        // A second logical stream (chained) after ours.
        val chained = File(dir, "c.opus").apply { writeBytes(synthetic() + synthetic().let { s -> s.copyOf().also { it[14] = 0x99.toByte() } }) }
        assertFailsWith<OggOpusException> { OggOpusTags.rewrite(chained) { it.add("A", "b") } }
        // Garbage.
        val junk = File(dir, "j.opus").apply { writeBytes(ByteArray(100) { 3 }) }
        assertFailsWith<OggOpusException> { OggOpusTags.read(junk) }
        // The file is left as it was on refusal.
        val original = chained.readBytes()
        runCatching { OggOpusTags.rewrite(chained) { } }
        assertContentEquals(original, chained.readBytes())
    }

    @Test fun aPageWithABadCrcIsRefusedAsDamagedAndTheFileIsLeftAlone() {
        for (target in listOf("audio", "tags")) {
            val bytes = File(dir, "src.opus").apply { writeBytes(synthetic()) }.let { OggOpusTags.pages(it.inputStream().buffered()) }
            val out = ByteArrayOutputStream()
            bytes.forEachIndexed { i, p ->
                val enc = p.encode()
                // Flip one body byte without fixing the CRC: page 1 holds the comments, the last page is audio.
                if ((target == "audio" && i == bytes.lastIndex) || (target == "tags" && i == 1)) enc[enc.size - 1] = (enc[enc.size - 1].toInt() xor 0x01).toByte()
                out.write(enc)
            }
            val f = File(dir, "damaged-$target.opus").apply { writeBytes(out.toByteArray()) }
            val original = f.readBytes()
            assertFailsWith<OggOpusDamagedException>(target) { OggOpusTags.rewrite(f) { it.set("x", "TITLE") } }
            assertContentEquals(original, f.readBytes(), target)
        }
    }

    @Test fun commentPagesUseGranuleMinusOneUntilThePacketEndsAndKeepEndOfStream() {
        val pages = OggOpusTags.paginate(ByteArray(255 * 255 * 2 + 10), serial = 7, firstSequence = 1)
        assertTrue(pages.size >= 3)
        assertTrue(pages.dropLast(1).all { it.granule == -1L })
        assertEquals(0L, pages.last().granule)
        assertTrue(pages.none { it.endsStream })
        val single = OggOpusTags.paginate(ByteArray(10), serial = 7, firstSequence = 1, endsStream = true)
        assertEquals(1, single.size)
        assertEquals(0L, single.single().granule)
        assertTrue(single.single().endsStream)
        // A headers-only file keeps its end-of-stream flag through a rewrite.
        val serial = 0x55
        val head = "OpusHead".encodeToByteArray() + byteArrayOf(1, 1, 0x38, 1, 0x80.toByte(), 0xBB.toByte(), 0, 0, 0, 0, 0)
        val tags = "OpusTags".encodeToByteArray() + byteArrayOf(4, 0, 0, 0) + "test".encodeToByteArray() + byteArrayOf(0, 0, 0, 0)
        val f = File(dir, "headers.opus").apply {
            writeBytes(OggPage(0x02, 0, serial, 0, intArrayOf(head.size), head).encode() + OggOpusTags.paginate(tags, serial, 1, endsStream = true).single().encode())
        }
        OggOpusTags.rewrite(f) { it.set("Only headers", "TITLE") }
        assertTrue(pages(f).last().endsStream)
        assertEquals("Only headers", OggOpusTags.read(f).first("TITLE"))
    }

    @Test fun unpaddedPictureBase64IsAccepted() {
        val block = OggOpusTags.pictureBlock(byteArrayOf(1, 2, 3, 4, 5), "image/jpeg")
        val padded = OggOpusTags.encodePicture(block)
        val unpadded = padded.trimEnd('=')
        assertTrue(padded != unpadded) // this block's base64 needs padding
        assertContentEquals(block, OggOpusTags.decodePicture(unpadded))
        assertContentEquals(block, OggOpusTags.decodePicture(padded))
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5), OggOpusTags.pictureData(OggOpusTags.decodePicture(unpadded)!!))
    }

    @Test fun durationFromLastPageGranule() {
        // Fixture: last granule 19512, pre-skip 312 → (19512 − 312) / 48 kHz = 400 ms.
        assertEquals(400L, OggOpusTags.durationMs(fixture()))
        // TagReader surfaces it (plus the 48 kHz decode rate), so no retriever pass is needed.
        val tags = TagReader.read(fixture("read.opus"))
        assertEquals("Sine", tags.title)
        assertEquals(400L, tags.durationMs)
        assertEquals(48_000, tags.sampleRate)
        assertTrue((tags.bitrate ?: 0) > 0)
    }

    @Test fun durationIsNullRatherThanGuessed() {
        val bytes = fixture().readBytes()
        val truncated = File(dir, "truncated.opus").apply { writeBytes(bytes.copyOf(bytes.size - 10)) }
        assertNull(OggOpusTags.durationMs(truncated))
        // Chained streams (the same file twice) would report only the last link's granule.
        val chained = File(dir, "chained.opus").apply { writeBytes(bytes + bytes) }
        assertNull(OggOpusTags.durationMs(chained))
        assertNull(OggOpusTags.durationMs(File(dir, "missing.opus")))
    }

    @Test fun editFormMatchesTagEdit() {
        val c = OggOpusTags.read(fixture())
        val e = TagWriter.fromComments(c, "fallback")
        assertEquals(TagEdit(title = "Sine"), e.copy(artist = "", album = "", albumArtist = "", genre = "", year = "", track = "", disc = "", lyrics = ""))
    }
}

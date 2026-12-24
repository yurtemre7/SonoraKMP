package de.yurtemre.sonora.shared.scan

import de.yurtemre.sonora.shared.fileops.AudioFormatSniffer
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TagReaderTest {
    private val dir: File = Files.createTempDirectory("tagreader").toFile()

    @AfterTest fun cleanup() { dir.deleteRecursively() }

    @Test fun artlessFileReadsTagsWithoutPicture() {
        // No embedded picture: tags still come back complete from jaudiotagger alone; a missing
        // picture must not be treated as a parse failure needing the retriever fallback.
        val f = AudioFixtures.mp3(File(dir, "song.mp3"), "Artless")
        val tags = TagReader.read(f, withPicture = true)
        assertEquals("Artless", tags.title)
        assertEquals("Artist", tags.artist)
        assertNull(tags.picture)
        assertTrue((tags.durationMs ?: 0) > 0)
        assertTrue(tags.lyricsChecked)
    }

    /** The formats of a normal library, tagged by the app's own editor: what the background pass (LIB-31) gets from each. */
    @Test fun detailsOfEveryCommonFormat() {
        for (ext in listOf("mp3", "flac", "m4a", "ogg", "opus")) {
            val f = File(dir, "tone.$ext")
            javaClass.getResourceAsStream("/tags/tone.$ext")!!.use { i -> f.outputStream().use { i.copyTo(it) } }
            val container = AudioFormatSniffer.sniff(f.readBytes().copyOf(AudioFormatSniffer.HEAD_BYTES), ext)
            val base = TagWriter.read(f, container, "x")
            TagWriter.write(f, container, base.copy(genre = "City pop"), base)
            val d = TagReader.details(f)!!
            assertEquals("City pop", d.genre, ext)
            assertTrue((d.bitrate ?: 0) > 0, "$ext bitrate")
            assertTrue((d.sampleRate ?: 0) >= 8_000, "$ext sample rate")
            assertTrue(d.known, ext)
        }
    }

    /** ID3 may store the genre as a number: the name is what counts. */
    @Test fun numberedGenresGetTheirName() {
        assertEquals("Rock", TagReader.details(AudioFixtures.mp3(File(dir, "a.mp3"), "A", genre = "17"))!!.genre)
        assertEquals("Rock", TagReader.details(AudioFixtures.mp3(File(dir, "b.mp3"), "B", genre = "(17)"))!!.genre)
        assertEquals("Hard Rock", TagReader.details(AudioFixtures.mp3(File(dir, "c.mp3"), "C", genre = "(17)Hard Rock"))!!.genre)
        assertEquals("(What)", TagReader.details(AudioFixtures.mp3(File(dir, "d.mp3"), "D", genre = "(What)"))!!.genre)
    }

    @Test fun aMissingFileIsNotAFileWithoutTags() = assertNull(TagReader.details(File(dir, "gone.mp3")))
}

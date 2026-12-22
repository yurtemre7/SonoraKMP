package de.yurtemre.sonora.shared.scan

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
}

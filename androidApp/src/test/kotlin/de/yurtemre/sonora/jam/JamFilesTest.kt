package de.yurtemre.sonora.jam

import de.yurtemre.sonora.shared.jam.MAX_FETCH_BYTES
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class JamFilesTest {
    @get:Rule val temp = TemporaryFolder()

    private val files get() = JamFiles(File(temp.root, "cache"))

    @Test fun aSongArrivesAsItWas() = runBlocking {
        val song = temp.newFile("Song.FLAC").apply { writeBytes(ByteArray(2_500) { it.toByte() }) }
        val source = files.open(song.path)!!
        assertEquals("flac", source.extension)
        assertEquals(2_500L, source.size)
        var path: String? = null
        source.use {
            while (true) {
                val piece = it.nextBase64(1_000).ifEmpty { break }
                path = files.append(path, it.extension, piece)
            }
        }
        assertArrayEquals(song.readBytes(), File(path!!).readBytes())
        assertEquals("flac", File(path!!).extension)
    }

    @Test fun twoSongsDoNotShareAFileAndClearRemovesBoth() = runBlocking {
        val first = assertNotNullPath(files.append(null, "mp3", "AAAA"))
        val second = assertNotNullPath(files.append(null, "mp3", "AAAA"))
        assertEquals(2, setOf(first, second).size)
        files.clear()
        assertEquals(listOf(false, false), listOf(first, second).map { File(it).exists() })
    }

    @Test fun missingEmptyAndHugeFilesAndBadDataAreRefused() = runBlocking {
        assertNull(files.open(File(temp.root, "gone.mp3").path))
        assertNull(files.open(temp.newFile("empty.mp3").path))
        val huge = temp.newFile("huge.wav")
        RandomAccessFile(huge, "rw").use { it.setLength(MAX_FETCH_BYTES + 1) }
        assertNull(files.open(huge.path))
        assertNull(files.append(null, "mp3", "not base64!"))
    }

    private fun assertNotNullPath(path: String?): String {
        assertNotNull(path)
        return path!!
    }
}

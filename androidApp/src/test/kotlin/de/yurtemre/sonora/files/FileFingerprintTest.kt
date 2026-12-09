package de.yurtemre.sonora.files

import de.yurtemre.sonora.shared.model.Song
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class FileFingerprintTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("file-fingerprint-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun songFor(id: Long, file: File): Song = Song(
        id = id,
        title = "T$id",
        artist = "A$id",
        album = "Al",
        durationMs = 180_000L,
        filePath = file.absolutePath,
        fileSize = file.length(),
    )

    @Test
    fun identicalFilesShareFingerprintAndUniqueSizesAreSkipped() {
        val bytes = ByteArray(256 * 1024) { (it % 251).toByte() }
        val a = File(tempDir, "a.mp3").apply { writeBytes(bytes) }
        val b = File(tempDir, "different_name.mp3").apply { writeBytes(bytes) }
        val unique = File(tempDir, "unique.mp3").apply { writeBytes(ByteArray(1024) { 7 }) }

        val hashes = FileFingerprint.hashSameSizeCandidates(listOf(songFor(1, a), songFor(2, b), songFor(3, unique)))
        assertEquals(2, hashes.size)
        assertEquals(hashes[1L], hashes[2L])
        assertFalse(3L in hashes)
    }

    @Test
    fun sameSizeDifferentMiddleContentProducesDifferentFingerprints() {
        val bytesA = ByteArray(256 * 1024) { 1 }
        val bytesB = bytesA.copyOf().also { it[128 * 1024] = 99 }
        val a = File(tempDir, "a.flac").apply { writeBytes(bytesA) }
        val b = File(tempDir, "b.flac").apply { writeBytes(bytesB) }

        val hashes = FileFingerprint.hashSameSizeCandidates(listOf(songFor(1, a), songFor(2, b)))
        assertTrue(1L in hashes && 2L in hashes)
        assertNotEquals(hashes[1L], hashes[2L])
    }
}

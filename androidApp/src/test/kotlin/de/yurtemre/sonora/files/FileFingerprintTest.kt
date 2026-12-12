package de.yurtemre.sonora.files

import de.yurtemre.sonora.shared.model.Song
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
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
        FileFingerprint.clearCache()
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
    fun identicalFilesShareFingerprintAndUniqueSizesAreSkipped() = runBlocking {
        val bytes = ByteArray(300 * 1024) { (it % 251).toByte() }
        val a = File(tempDir, "a.mp3").apply { writeBytes(bytes) }
        val b = File(tempDir, "different_name.mp3").apply { writeBytes(bytes) }
        val unique = File(tempDir, "unique.mp3").apply { writeBytes(ByteArray(1024) { 7 }) }

        val hashes = FileFingerprint.hashSameSizeCandidates(listOf(songFor(1, a), songFor(2, b), songFor(3, unique)))
        assertEquals(2, hashes.size)
        assertEquals(hashes[1L], hashes[2L])
        assertFalse(3L in hashes)
    }

    @Test
    fun sameSizeDifferentMiddleContentProducesNoMatch() = runBlocking {
        val bytesA = ByteArray(300 * 1024) { 1 }
        val bytesB = bytesA.copyOf().also { it[150 * 1024] = 99 }
        val a = File(tempDir, "a.flac").apply { writeBytes(bytesA) }
        val b = File(tempDir, "b.flac").apply { writeBytes(bytesB) }

        val hashes = FileFingerprint.hashSameSizeCandidates(listOf(songFor(1, a), songFor(2, b)))
        // Sample hashes already diverge, so neither file needs full-file hashing.
        assertTrue(hashes.isEmpty())
    }

    @Test
    fun sameSizeDifferingOnlyOutsideSampledRegionsAreNotMatched() = runBlocking {
        // 300 KiB file: sampled regions are [0..64 KiB), [118..182 KiB), and [236..300 KiB).
        // Offset 80 KiB sits strictly between the head and middle sampled regions.
        val bytesA = ByteArray(300 * 1024) { (it % 199).toByte() }
        val bytesB = bytesA.copyOf().also { it[80 * 1024] = (it[80 * 1024].toInt() xor 0xFF).toByte() }
        val a = File(tempDir, "a.flac").apply { writeBytes(bytesA) }
        val b = File(tempDir, "b.flac").apply { writeBytes(bytesB) }

        // Confirm the fast sample pre-filter collides, then full-file verification distinguishes them.
        assertEquals(FileFingerprint.sampleHash(a), FileFingerprint.sampleHash(b))

        val hashes = FileFingerprint.hashSameSizeCandidates(listOf(songFor(1, a), songFor(2, b)))
        assertTrue(1L in hashes && 2L in hashes)
        assertNotEquals(hashes[1L], hashes[2L])
    }
}

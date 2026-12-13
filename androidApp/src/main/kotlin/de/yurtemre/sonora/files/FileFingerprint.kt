package de.yurtemre.sonora.files

import de.yurtemre.sonora.shared.model.Song
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Two-stage content fingerprint for exact-file duplicate detection:
 * 1. Unique-sized files perform zero IO.
 * 2. Same-size candidates are pre-filtered by a fast 3-region sample hash (head, middle, tail + length).
 * 3. Only files whose sample hashes collide are verified with a full-file SHA-256 so an "exact file copy" match
 *    never reports a false positive when two same-size files differ outside the sampled regions.
 */
object FileFingerprint {
    private const val CHUNK_BYTES = 64 * 1024
    private const val FULL_HASH_THRESHOLD = CHUNK_BYTES * 3L

    // filePath -> (fileSig "$size:$lastModifiedMs" to hash)
    private val sampleCache = ConcurrentHashMap<String, Pair<String, String>>()
    private val fullCache = ConcurrentHashMap<String, Pair<String, String>>()

    internal fun clearCache() {
        sampleCache.clear()
        fullCache.clear()
    }

    suspend fun hashSameSizeCandidates(songs: List<Song>): Map<Long, String> {
        val bySize = HashMap<Long, MutableList<Pair<Song, File>>>()
        for (song in songs) {
            if (song.id <= 0L) continue // virtual CUE track shares the album image file
            val file = File(song.filePath)
            val size = song.fileSize?.takeIf { it > 0L }
                ?: file.takeIf { it.isFile }?.length()?.takeIf { it > 0L }
                ?: continue
            bySize.getOrPut(size) { ArrayList() }.add(song to file)
        }
        val out = HashMap<Long, String>()
        for ((size, group) in bySize) {
            if (group.size < 2) continue
            if (size <= FULL_HASH_THRESHOLD) {
                for ((song, file) in group) {
                    currentCoroutineContext().ensureActive()
                    cachedFullSha256(file)?.let { out[song.id] = it }
                }
                continue
            }
            val bySample = HashMap<String, MutableList<Pair<Song, File>>>()
            for (entry in group) {
                currentCoroutineContext().ensureActive()
                val sample = cachedSampleHash(entry.second) ?: continue
                bySample.getOrPut(sample) { ArrayList() }.add(entry)
            }
            for (sampleGroup in bySample.values) {
                if (sampleGroup.size < 2) continue
                for ((song, file) in sampleGroup) {
                    currentCoroutineContext().ensureActive()
                    cachedFullSha256(file)?.let { out[song.id] = it }
                }
            }
        }
        return out
    }

    private fun fileSig(file: File): String? {
        if (!file.isFile || !file.canRead()) return null
        val len = file.length()
        if (len <= 0L) return null
        return "$len:${file.lastModified()}"
    }

    private suspend fun cachedSampleHash(file: File): String? {
        currentCoroutineContext().ensureActive()
        val sig = fileSig(file) ?: return null
        val key = file.path
        sampleCache[key]?.takeIf { it.first == sig }?.let { return it.second }
        val hash = sampleHash(file) ?: return null
        sampleCache[key] = sig to hash
        return hash
    }

    private suspend fun cachedFullSha256(file: File): String? {
        currentCoroutineContext().ensureActive()
        val sig = fileSig(file) ?: return null
        val key = file.path
        fullCache[key]?.takeIf { it.first == sig }?.let { return it.second }
        val hash = fullSha256(file) ?: return null
        fullCache[key] = sig to hash
        return hash
    }

    internal fun sampleHash(file: File): String? {
        if (!file.isFile || !file.canRead()) return null
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val len = raf.length()
                if (len <= 0L) return null
                val md = MessageDigest.getInstance("SHA-256")
                md.update(ByteBuffer.allocate(8).putLong(len).array())
                val buf = ByteArray(CHUNK_BYTES)
                if (len <= FULL_HASH_THRESHOLD) {
                    var remaining = len
                    while (remaining > 0L) {
                        val n = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                        if (n <= 0) break
                        md.update(buf, 0, n)
                        remaining -= n
                    }
                } else {
                    val offsets = longArrayOf(0L, (len - CHUNK_BYTES) / 2L, len - CHUNK_BYTES)
                    for (offset in offsets) {
                        raf.seek(offset)
                        var toRead = CHUNK_BYTES
                        while (toRead > 0) {
                            val n = raf.read(buf, 0, toRead)
                            if (n <= 0) break
                            md.update(buf, 0, n)
                            toRead -= n
                        }
                    }
                }
                md.digest().joinToString("") { "%02x".format(it) }
            }
        }.getOrNull()
    }

    internal suspend fun fullSha256(file: File): String? {
        if (!file.isFile || !file.canRead()) return null
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(CHUNK_BYTES)
            FileInputStream(file).use { input ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }
}

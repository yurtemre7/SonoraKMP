package de.yurtemre.sonora.files

import de.yurtemre.sonora.shared.model.Song
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Fast content fingerprint for duplicate detection: only hashes songs that share the exact same non-zero file size,
 * reading up to three 64 KiB windows (head, middle, tail) plus the byte length so unique-sized files perform zero IO.
 */
object FileFingerprint {
    private const val CHUNK_BYTES = 64 * 1024
    private const val FULL_HASH_THRESHOLD = CHUNK_BYTES * 3L

    fun hashSameSizeCandidates(songs: List<Song>): Map<Long, String> {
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
        for (group in bySize.values) {
            if (group.size < 2) continue
            for ((song, file) in group) {
                fingerprint(file)?.let { out[song.id] = it }
            }
        }
        return out
    }

    internal fun fingerprint(file: File): String? {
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
}

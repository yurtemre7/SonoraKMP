package de.yurtemre.sonora.jam

import de.yurtemre.sonora.shared.jam.MAX_FETCH_BYTES
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Base64
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The song files a Jam sends ([open]) and receives ([append], below [dir]); all of it off the main thread. */
class JamFiles(private val dir: File, private val io: CoroutineDispatcher = Dispatchers.IO) {
    /** Null when [path] is unreadable, empty or larger than a Jam may send. */
    suspend fun open(path: String): JamSongSource? = withContext(io) {
        val file = File(path)
        val bytes = file.length()
        if (!file.isFile || !file.canRead() || bytes !in 1..MAX_FETCH_BYTES) return@withContext null
        object : JamSongSource {
            override val extension = safeExtension(file.extension)
            override val size = bytes
            private val input: InputStream = FileInputStream(file)

            override suspend fun nextBase64(maxBytes: Int): String = withContext(io) {
                val buffer = ByteArray(maxBytes)
                var filled = 0
                while (filled < maxBytes) {
                    val n = input.read(buffer, filled, maxBytes - filled)
                    if (n < 0) break
                    filled += n
                }
                Base64.getEncoder().encodeToString(if (filled == maxBytes) buffer else buffer.copyOf(filled))
            }

            override fun close() = input.close()
        }
    }

    /** Appends [dataBase64] to the file at [path] (null = a new one) and returns its path; null when that fails. */
    suspend fun append(path: String?, extension: String, dataBase64: String): String? = withContext(io) {
        runCatching {
            val file = path?.let(::File) ?: File(dir.apply { mkdirs() }, "jam_${System.nanoTime()}.${safeExtension(extension)}")
            val data = Base64.getDecoder().decode(dataBase64)
            FileOutputStream(file, path != null).use { it.write(data) }
            file.absolutePath
        }.getOrNull()
    }

    /** Fetched songs belong to one Jam only. */
    fun clear() {
        runCatching { dir.deleteRecursively() }
    }

    private fun safeExtension(raw: String) = raw.lowercase().filter { it.isLetterOrDigit() }.take(8).ifEmpty { "audio" }
}

package de.yurtemre.sonora.shared.library.chapters

import java.io.File
import java.io.RandomAccessFile

/** Reads the embedded chapters of a local audio file; empty on any failure (missing file, unreadable, no chapters). */
object FileChapters {
    fun read(path: String, durationMs: Long = 0L): List<Chapter> = try {
        RandomAccessFile(File(path), "r").use { raf ->
            ChapterReader.read(
                object : ByteSource {
                    override val length: Long get() = raf.length()
                    override fun read(offset: Long, size: Int): ByteArray {
                        if (offset < 0 || offset >= raf.length() || size <= 0) return ByteArray(0)
                        val n = minOf(size.toLong(), raf.length() - offset).toInt()
                        val buf = ByteArray(n)
                        raf.seek(offset)
                        raf.readFully(buf)
                        return buf
                    }
                },
                durationMs,
            )
        }
    } catch (_: Throwable) {
        emptyList()
    }
}

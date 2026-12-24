package de.yurtemre.sonora.shared.scan

import java.io.File
import java.io.RandomAccessFile

/**
 * Which MP4 files the tag library can't edit safely. The index (`moov`) says where in the file the audio is. When it
 * comes before the audio and grows, everything behind it moves; jaudiotagger then corrects the 32-bit offsets (`stco`)
 * but not the 64-bit ones (`co64`), and reports success although the file plays noise from there on.
 */
internal object Mp4Layout {
    private val CONTAINERS = setOf("moov", "trak", "mdia", "minf", "stbl")

    /** False also for a file this can't make sense of: the tag library rejects those itself. */
    fun editBreaksAudio(file: File): Boolean = RandomAccessFile(file, "r").use { f ->
        var longOffsets = false
        forEachAtom(f, 0, f.length()) { type, from, to ->
            when (type) {
                "moov" -> if (hasLongOffsets(f, from, to)) longOffsets = true
                "mdat" -> if (longOffsets) return true
            }
        }
        false
    }

    private fun hasLongOffsets(f: RandomAccessFile, from: Long, to: Long): Boolean {
        forEachAtom(f, from, to) { type, start, end ->
            if (type == "co64" || type in CONTAINERS && hasLongOffsets(f, start, end)) return true
        }
        return false
    }

    /** Calls [block] with the type and the content range of each atom between [from] and [to]. */
    private inline fun forEachAtom(f: RandomAccessFile, from: Long, to: Long, block: (type: String, from: Long, to: Long) -> Unit) {
        var at = from
        val name = ByteArray(4)
        while (at + 8 <= to) {
            f.seek(at)
            val short = f.readInt().toLong() and 0xFFFFFFFFL
            f.readFully(name)
            val header = if (short == 1L) 16 else 8
            if (at + header > to) return
            val size = when (short) {
                0L -> to - at // up to the end
                1L -> f.readLong()
                else -> short
            }
            if (size < header || size > to - at) return
            block(String(name, Charsets.ISO_8859_1), at + header, at + size)
            at += size
        }
    }
}

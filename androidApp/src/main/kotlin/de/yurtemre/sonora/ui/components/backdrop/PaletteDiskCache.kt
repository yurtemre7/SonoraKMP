package de.yurtemre.sonora.ui.components.backdrop

import de.yurtemre.sonora.shared.model.CornerPalette
import java.io.File
import java.security.MessageDigest

/**
 * Tiny on-disk cache of raw corner palettes, one ~40 byte file per cover under [dir]. The file name is a hash of the
 * artwork path plus its modification time, so replaced artwork misses instead of serving stale colours. Every
 * operation is best effort: any I/O problem is treated as a miss.
 */
internal class PaletteDiskCache(private val dir: File, private val maxEntries: Int = 512) {

    fun read(path: String, mtime: Long): CornerPalette? = try {
        File(dir, fileName(path, mtime)).takeIf { it.isFile }?.readText()?.let(::parse)
    } catch (_: Throwable) {
        null
    }

    fun write(path: String, mtime: Long, palette: CornerPalette) {
        try {
            dir.mkdirs()
            val target = File(dir, fileName(path, mtime))
            val tmp = File(dir, target.name + ".tmp")
            tmp.writeText(serialize(palette))
            if (!tmp.renameTo(target)) tmp.delete()
            prune()
        } catch (_: Throwable) {
            // Cache only; ignore.
        }
    }

    private fun prune() {
        val files = dir.listFiles() ?: return
        if (files.size <= maxEntries) return
        files.sortedBy { it.lastModified() }.take(files.size - maxEntries * 3 / 4).forEach { it.delete() }
    }

    companion object {
        private const val VERSION = "v1"

        /** Stable file name for [path] at [mtime]; hex SHA-1 so it is filesystem safe whatever the path holds. */
        fun fileName(path: String, mtime: Long): String {
            val digest = MessageDigest.getInstance("SHA-1").digest("$path\u0000$mtime".toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun serialize(p: CornerPalette): String =
            listOf(VERSION, p.topStart, p.topEnd, p.bottomStart, p.bottomEnd).joinToString(",")

        /** Inverse of [serialize]; null for anything malformed or from another [VERSION]. */
        fun parse(text: String): CornerPalette? {
            val parts = text.trim().split(',')
            if (parts.size != 5 || parts[0] != VERSION) return null
            val c = parts.drop(1).map { it.toIntOrNull() ?: return null }
            return CornerPalette(c[0], c[1], c[2], c[3])
        }
    }
}

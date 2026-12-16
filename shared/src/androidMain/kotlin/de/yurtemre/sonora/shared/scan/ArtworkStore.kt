package de.yurtemre.sonora.shared.scan

import java.io.File

/**
 * File layout and replace rules of the thumbnail cache (`art_album_<id>.jpg`, `.none`, `.ver`, `.jpg.tmp`),
 * pure `java.io` so it is host-testable. A thumbnail is only ever replaced by renaming a finished temp file
 * over it: an older thumbnail keeps being served while its successor is produced, and stays if that fails.
 */
class ArtworkStore(val dir: File, private val version: String = ArtworkCache.MARKER_VERSION) {
    fun artFile(albumId: Long) = File(dir, "art_album_$albumId.jpg")
    fun noneMarker(albumId: Long) = File(dir, "art_album_$albumId.none")
    fun versionFile(albumId: Long) = File(dir, "art_album_$albumId.ver")
    fun tmpFile(albumId: Long) = File(dir, "art_album_$albumId.jpg.tmp")

    /** Cached thumbnail (of any generation), or null. */
    fun cachedPath(albumId: Long): String? =
        artFile(albumId).takeIf { it.isFile && it.length() > 0 }?.absolutePath

    private fun readStamp(f: File): String? = runCatching { f.takeIf { it.isFile }?.readText() }.getOrNull()

    fun hasValidMarker(albumId: Long): Boolean = readStamp(noneMarker(albumId)) == version

    /** True when a thumbnail exists and was written (or confirmed best possible) by the current generation. */
    fun isCurrent(albumId: Long): Boolean = cachedPath(albumId) != null && readStamp(versionFile(albumId)) == version

    /** Nothing cached and no valid "no art" marker, or a cached thumbnail of an older generation. */
    fun needsExtraction(albumId: Long): Boolean = when {
        albumId <= 0 -> false
        cachedPath(albumId) == null -> !hasValidMarker(albumId)
        else -> !isCurrent(albumId)
    }

    /**
     * Produces a thumbnail into the temp file via [produce] and swaps it in. Returns the path on success; on
     * failure the previous thumbnail (if any) is untouched.
     */
    fun write(albumId: Long, produce: (tmp: File) -> Boolean): String? {
        dir.mkdirs()
        val tmp = tmpFile(albumId)
        val target = artFile(albumId)
        val ok = try {
            produce(tmp) && tmp.length() > 0
        } catch (_: Throwable) {
            false
        }
        if (!ok) {
            tmp.delete()
            return null
        }
        if (!tmp.renameTo(target)) {
            // Some filesystems refuse to rename over an existing file; the replacement is complete by now.
            target.delete()
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return null
            }
        }
        markCurrent(albumId)
        return target.absolutePath
    }

    /** Stamps the thumbnail as current-generation (also used for folder art copied in by the scanner). */
    fun markCurrent(albumId: Long) {
        runCatching { dir.mkdirs(); versionFile(albumId).writeText(version); noneMarker(albumId).delete() }
    }

    fun markNone(albumId: Long) {
        runCatching { dir.mkdirs(); noneMarker(albumId).writeText(version) }
    }

    /** Deletes cache entries whose album id is not in [keepAlbumIds]. */
    fun prune(keepAlbumIds: Set<Long>) {
        dir.listFiles()?.forEach { f ->
            val m = PRUNE_REGEX.matchEntire(f.name) ?: return@forEach
            val id = m.groupValues[1].toLongOrNull() ?: return@forEach
            if (id !in keepAlbumIds) f.delete()
        }
    }

    private companion object {
        val PRUNE_REGEX = Regex("""^art_album_(\d+)\.(jpg|none|ver|jpg\.tmp)$""")
    }
}

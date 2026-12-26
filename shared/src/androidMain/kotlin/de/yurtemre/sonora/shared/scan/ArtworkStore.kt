package de.yurtemre.sonora.shared.scan

import java.io.File

/**
 * File layout and replace rules of the thumbnail cache, pure `java.io` so it is host-testable.
 *
 * Thumbnails are versioned by file name: `art_album_<id>.<stamp>.jpg`. The `.ver` file names the current one
 * (`<generation>:<stamp>`; a bare `<generation>` means the legacy unversioned `art_album_<id>.jpg`), `.none`
 * marks "no art". A new thumbnail is written to a unique temp file and renamed to a fresh name, so it never
 * overwrites a working file: the old thumbnail is served until the `.ver` points at the new one and is
 * pruned after a day. Because the path changes, the database row and every cache keyed by path update.
 */
class ArtworkStore(val dir: File, private val version: String = ArtworkCache.MARKER_VERSION) {
    fun noneMarker(albumId: Long) = File(dir, "art_album_$albumId.none")
    fun versionFile(albumId: Long) = File(dir, "art_album_$albumId.ver")
    private fun legacyFile(albumId: Long) = File(dir, "art_album_$albumId.jpg")
    private fun stampedFile(albumId: Long, stamp: String) = File(dir, "art_album_$albumId.$stamp.jpg")

    private class Ver(val generation: String, val stamp: String?)

    private fun readVer(albumId: Long): Ver? {
        val text = runCatching { versionFile(albumId).takeIf { it.isFile }?.readText() }.getOrNull()?.trim()
            ?.takeIf { it.isNotEmpty() } ?: return null
        val i = text.indexOf(':')
        return if (i < 0) Ver(text, null) else Ver(text.substring(0, i), text.substring(i + 1).takeIf { it.isNotEmpty() })
    }

    /** The file the `.ver` points at, else the legacy file, when it exists and is not empty. */
    private fun currentFile(albumId: Long): File? {
        val stamp = readVer(albumId)?.stamp
        if (stamp != null) stampedFile(albumId, stamp).takeIf { it.isFile && it.length() > 0 }?.let { return it }
        return legacyFile(albumId).takeIf { it.isFile && it.length() > 0 }
    }

    /** Cached thumbnail (of any generation), or null. */
    fun cachedPath(albumId: Long): String? = currentFile(albumId)?.absolutePath

    fun hasValidMarker(albumId: Long): Boolean =
        runCatching { noneMarker(albumId).takeIf { it.isFile }?.readText() }.getOrNull() == version

    /** True when a thumbnail exists and was written (or confirmed best possible) by the current generation. */
    fun isCurrent(albumId: Long): Boolean = currentFile(albumId) != null && readVer(albumId)?.generation == version

    /** Nothing cached and no valid "no art" marker, or a cached thumbnail of an older generation. */
    fun needsExtraction(albumId: Long): Boolean = when {
        albumId <= 0 -> false
        cachedPath(albumId) == null -> !hasValidMarker(albumId)
        else -> !isCurrent(albumId)
    }

    private fun stateFile(albumId: Long) = File(dir, "art_album_$albumId.src")

    /** What [rememberState] stored at the last look; null = never, or by an older version. */
    fun seenState(albumId: Long): String? = runCatching { stateFile(albumId).takeIf { it.isFile }?.readText() }.getOrNull()
    fun rememberState(albumId: Long, state: String) {
        runCatching { dir.mkdirs(); stateFile(albumId).writeText(state) }
    }

    /** The album had a cover and has none now. Its file stays for a day, like one that was replaced. */
    fun drop(albumId: Long) {
        val current = currentFile(albumId)
        markNone(albumId)
        versionFile(albumId).delete()
        legacyFile(albumId).delete()
        current?.setLastModified(System.currentTimeMillis())
    }

    /** True for a file of this cache whose album was found to have no cover. */
    fun isDropped(file: File): Boolean {
        val id = PRUNE_REGEX.matchEntire(file.name)?.groupValues?.get(1)?.toLongOrNull() ?: return false
        return cachedPath(id) == null && hasValidMarker(id)
    }

    /**
     * Produces a thumbnail into a unique temp file via [produce], renames it to a new versioned name and points
     * the `.ver` at it. Returns the new path; on failure the previous thumbnail (if any) is untouched.
     */
    fun write(albumId: Long, produce: (tmp: File) -> Boolean): String? {
        dir.mkdirs()
        val previous = currentFile(albumId)
        val tmp = try { File.createTempFile("art_album_$albumId.", ".tmp", dir) } catch (_: Throwable) { return null }
        val ok = try {
            produce(tmp) && tmp.length() > 0
        } catch (_: Throwable) {
            false
        }
        if (!ok) {
            tmp.delete()
            return null
        }
        // Looked again and it is the same picture: keep the name, so nothing that shows it loads it anew.
        if (previous != null && previous.length() == tmp.length() && previous.readBytes().contentEquals(tmp.readBytes())) {
            tmp.delete()
            markCurrent(albumId)
            return previous.absolutePath
        }
        var target: File
        var n = 0
        do {
            target = stampedFile(albumId, newStamp(n++))
        } while (target.exists())
        // The name is new, so this never replaces a working thumbnail; if it fails the old one stays.
        if (!tmp.renameTo(target)) {
            tmp.delete()
            return null
        }
        commit(albumId, target.name.removePrefix("art_album_$albumId.").removeSuffix(".jpg"))
        // The superseded file is kept (its mtime starts the grace): queued MediaItems, the notification and the widget still point at it.
        previous?.takeIf { it != target }?.setLastModified(System.currentTimeMillis())
        return target.absolutePath
    }

    private fun newStamp(n: Int): String = System.currentTimeMillis().toString(36) + if (n == 0) "" else "x$n"

    private fun commit(albumId: Long, stamp: String?) {
        runCatching {
            dir.mkdirs()
            val text = if (stamp == null) version else "$version:$stamp"
            val tmp = File.createTempFile("art_album_$albumId.", ".vtmp", dir)
            tmp.writeText(text)
            if (!tmp.renameTo(versionFile(albumId))) {
                versionFile(albumId).writeText(text)
                tmp.delete()
            }
            noneMarker(albumId).delete()
        }
    }

    /** Stamps the current thumbnail as current-generation without touching the file. */
    fun markCurrent(albumId: Long) {
        commit(albumId, readVer(albumId)?.stamp?.takeIf { stampedFile(albumId, it).isFile })
    }

    fun markNone(albumId: Long) {
        runCatching { dir.mkdirs(); noneMarker(albumId).writeText(version) }
    }

    /**
     * Deletes cache entries of albums not in [keepAlbumIds], and for kept albums the thumbnails (older than a
     * day, so queued items, the notification and the widget have moved on) that the `.ver` no longer points at, plus stale temp files.
     */
    fun prune(keepAlbumIds: Set<Long>, nowMs: Long = System.currentTimeMillis()) {
        val files = dir.listFiles() ?: return
        for (f in files) {
            val m = PRUNE_REGEX.matchEntire(f.name) ?: continue
            val id = m.groupValues[1].toLongOrNull() ?: continue
            val kind = m.groupValues[2]
            val old = nowMs - f.lastModified() > STALE_MS
            when {
                id !in keepAlbumIds -> f.delete()
                kind.endsWith("tmp") -> if (old) f.delete()
                kind.endsWith("jpg") -> if (nowMs - f.lastModified() > SUPERSEDED_MS && f != currentFile(id)) f.delete()
            }
        }
    }

    private companion object {
        const val STALE_MS = 60_000L
        const val SUPERSEDED_MS = 24 * 60 * 60_000L
        val PRUNE_REGEX = Regex("""^art_album_(\d+)\.(.+)$""")
    }
}

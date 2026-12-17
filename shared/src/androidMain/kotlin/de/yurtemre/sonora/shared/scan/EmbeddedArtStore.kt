package de.yurtemre.sonora.shared.scan

import java.io.File
import java.security.MessageDigest

/**
 * File layout and replace rules of `filesDir/embedded_art` (covers of directory-scanned songs), pure `java.io`
 * so it is host-testable. Same idea as [ArtworkStore]: the file name changes whenever the picture changes.
 *
 * A picture is stored as `<songId>.<stamp>.jpg`, the stamp being a hash of the picture bytes, so identical bytes
 * map to the same path (no rewrite, no churn) and a new picture gets a new path that the database row, Coil and
 * every `remember(path)` pick up. Writes go to a temp file that is renamed into place, so a half-written file is
 * never served. Nothing is deleted at write time: [prune] runs after a sync has committed and, for every file no
 * song row references, leaves an `.orphan` marker; the file goes [SUPERSEDED_MS] later (queued items, the
 * notification and the widget may still point at it), and is kept for good if a row references it again. The legacy unversioned `<songId>.jpg` keeps working for as long as a
 * song row points at it, and is replaced and pruned like any superseded file once the picture is re-read.
 */
class EmbeddedArtStore(val dir: File) {

    /** Stores [bytes] for [songId] and returns the path, or null when it can't be written. */
    fun write(songId: Long, bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        return try {
            dir.mkdirs()
            val target = File(dir, "$songId.${stamp(bytes)}.jpg")
            if (target.isFile && target.length() == bytes.size.toLong()) return target.absolutePath
            // createTempFile needs a prefix of 3+ chars, which a short song id is not.
            val tmp = File(dir, "$songId.${System.nanoTime().toString(36)}.tmp")
            try {
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(target)) { tmp.delete(); return null }
            } catch (t: Throwable) {
                tmp.delete()
                return null
            }
            target.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Copies the file at [path] from song [oldId] to [newId] (the scanner reassigned the id) and returns the new
     * path, or null when it can't be copied. The source stays: until the new row is committed the old one is still
     * the one in the database; afterwards [prune] retires it like any unreferenced file.
     */
    fun reassign(path: String, oldId: Long, newId: Long): String? {
        val src = File(path)
        if (src.parentFile != dir || !src.name.startsWith("$oldId.") || !src.isFile) return null
        val dst = File(dir, "$newId." + src.name.removePrefix("$oldId."))
        return try {
            if (!dst.isFile || dst.length() != src.length()) {
                val tmp = File(dir, "$newId.${System.nanoTime().toString(36)}.tmp")
                try {
                    src.copyTo(tmp, overwrite = true)
                    if (!tmp.renameTo(dst)) { tmp.delete(); return null }
                } catch (t: Throwable) { tmp.delete(); return null }
            }
            dst.absolutePath
        } catch (_: Throwable) { null }
    }

    /**
     * Call after a sync has committed, with the paths its rows reference ([currentPaths]; matched by file name inside
     * [dir]). Unreferenced covers get an `.orphan` marker the first time they are seen and are deleted once the marker
     * is older than the grace period; a file referenced again loses its marker. Stale temp files go after 60 s.
     */
    fun prune(currentPaths: Set<String>, nowMs: Long = System.currentTimeMillis()) {
        val files = dir.listFiles() ?: return
        val referenced = currentPaths.mapNotNullTo(HashSet()) { p -> File(p).takeIf { it.parentFile == dir }?.name }
        for (f in files) {
            if (f.name.endsWith(ORPHAN_SUFFIX)) {
                val cover = f.name.removeSuffix(ORPHAN_SUFFIX)
                when {
                    cover in referenced -> f.delete()
                    !File(dir, cover).exists() -> f.delete()
                    nowMs - f.lastModified() > SUPERSEDED_MS -> { File(dir, cover).delete(); f.delete() }
                }
                continue
            }
            val m = NAME_REGEX.matchEntire(f.name) ?: continue
            when {
                m.groupValues[3] == "tmp" -> if (nowMs - f.lastModified() > STALE_MS) f.delete()
                f.name in referenced -> Unit
                // The listing is a snapshot: an expired marker seen earlier in this loop may already have deleted f.
                else -> runCatching {
                    val marker = File(dir, f.name + ORPHAN_SUFFIX)
                    if (f.exists() && !marker.exists()) marker.writeText("")
                }
            }
        }
    }

    companion object {
        const val STALE_MS = 60_000L
        const val SUPERSEDED_MS = 24 * 60 * 60_000L
        private const val ORPHAN_SUFFIX = ".orphan"

        /** `<id>.jpg` (legacy), `<id>.<stamp>.jpg` and `<id>.<random>.tmp`. */
        private val NAME_REGEX = Regex("""^(\d+)(\.[0-9a-zA-Z_-]+)?\.(jpg|tmp)$""")

        /** 16 hex chars of the SHA-256 of [bytes]. */
        fun stamp(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).take(8).joinToString("") { "%02x".format(it) }
    }
}

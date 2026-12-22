package de.yurtemre.sonora.shared.scan

import java.io.File
import java.security.MessageDigest

/**
 * File layout and replace rules of `filesDir/embedded_art` (covers of directory-scanned songs), pure `java.io`
 * so it is host-testable. Same idea as [ArtworkStore]: the file name changes whenever the picture changes.
 *
 * A picture is stored as `<stamp>.jpg`, the stamp being a hash of the picture bytes, so identical bytes map to
 * the same path (no rewrite, no churn) — tracks of an album sharing one cover share one stored file — and a new
 * picture gets a new path that the database row, Coil and every `remember(path)` pick up. Writes go to a temp
 * file that is renamed into place, so a half-written file is never served. Nothing is deleted at write time:
 * [prune] runs after a sync has committed and, for every file no song row references, leaves an `.orphan` marker;
 * the file goes [SUPERSEDED_MS] later (queued items, the notification and the widget may still point at it), and
 * is kept for good if a row references it again — a shared cover therefore survives while any track still points
 * at it. The legacy per-song `<songId>.jpg` / `<songId>.<stamp>.jpg` names keep working for as long as a song row
 * points at them, and are replaced and pruned like any superseded file once the picture is re-read.
 */
class EmbeddedArtStore(val dir: File) {

    // Serializes the check-then-rename in write(): with stamp-keyed names, parallel parse workers storing the
    // same cover target the same file, and the size-based collision fallback must not race the first write.
    private val writeLock = Any()

    /**
     * Stores [bytes] and returns the path, or null when it can't be written. The file is keyed by the picture
     * stamp alone, so every song with the same cover points at the one stored file and repeat writes are a
     * hash + stat. [songId] only names the temp file and the collision fallback below. Safe to call
     * concurrently (the directory scan's parse pool does): the stamp is hashed outside [writeLock], and the
     * exists-check, temp write and rename happen under it, so identical covers stored in parallel land once
     * and a same-stamp/different-size collision can never clobber the shared file mid-race.
     */
    fun write(songId: Long, bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        return try {
            dir.mkdirs()
            val stamp = stamp(bytes)
            synchronized(writeLock) {
                val shared = File(dir, "$stamp.jpg")
                // A same-stamp file of a different size is a stamp collision (or corruption): never clobber a file
                // other rows may reference — fall back to this song's own versioned name.
                val target = if (shared.isFile && shared.length() != bytes.size.toLong()) File(dir, "$songId.$stamp.jpg") else shared
                if (target.isFile && target.length() == bytes.size.toLong()) return target.absolutePath
                val tmp = File(dir, "$songId.${System.nanoTime().toString(36)}.tmp")
                try {
                    tmp.writeBytes(bytes)
                    if (!tmp.renameTo(target)) { tmp.delete(); return null }
                } catch (t: Throwable) {
                    tmp.delete()
                    return null
                }
                target.absolutePath
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * The cover path for a song whose id changed from [oldId] to [newId] (the scanner reassigned it), or null
     * when it can't be carried over. A stamp-keyed shared cover needs no copy and keeps its path; a legacy
     * per-song file is copied to the new id's name. The source stays: until the new row is committed the old one
     * is still the one in the database; afterwards [prune] retires it like any unreferenced file.
     */
    fun reassign(path: String, oldId: Long, newId: Long): String? {
        val src = File(path)
        if (src.parentFile != dir || !src.isFile) return null
        // A stamp-keyed cover is shared and id-independent: the row keeps pointing at the same file.
        if (SHARED_REGEX.matches(src.name)) return src.absolutePath
        if (!src.name.startsWith("$oldId.")) return null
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

        /** A shared stamp-keyed cover: `<stamp>.jpg`. */
        private val SHARED_REGEX = Regex("""^[0-9a-f]{16}\.jpg$""")

        /** `<stamp>.jpg` (shared), `<id>.jpg` (legacy), `<id>.<stamp>.jpg` and `<id>.<random>.tmp`. */
        private val NAME_REGEX = Regex("""^(\d+|[0-9a-f]{16})(\.[0-9a-zA-Z_-]+)?\.(jpg|tmp)$""")

        /** 16 hex chars of the SHA-256 of [bytes]. */
        fun stamp(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).take(8).joinToString("") { "%02x".format(it) }
    }
}

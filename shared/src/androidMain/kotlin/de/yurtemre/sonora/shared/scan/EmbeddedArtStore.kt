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
 * never served. The superseded file stays for [SUPERSEDED_MS] (queued items, the notification and the widget still
 * point at it) and is pruned afterwards. The legacy unversioned `<songId>.jpg` keeps working for as long as a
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
            // The files this one supersedes start their grace now.
            filesOf(songId).filter { it != target }.forEach { it.setLastModified(System.currentTimeMillis()) }
            target.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    /** The song no longer has an embedded picture: its files start their grace, then [prune] removes them. */
    fun release(songId: Long) {
        filesOf(songId).forEach { it.setLastModified(System.currentTimeMillis()) }
    }

    /**
     * Carries the file at [path] over from song [oldId] to [newId] (the scanner reassigned the id) and returns the
     * new path, or null when it can't be moved.
     */
    fun reassign(path: String, oldId: Long, newId: Long): String? {
        val src = File(path)
        if (src.parentFile != dir || !src.name.startsWith("$oldId.") || !src.isFile) return null
        val dst = File(dir, "$newId." + src.name.removePrefix("$oldId."))
        return if (runCatching { src.renameTo(dst) }.getOrDefault(false)) dst.absolutePath else null
    }

    /**
     * Deletes files of songs not in [keepIds], stale temp files, and files no song points at ([currentPaths]) once
     * they are older than the grace period.
     */
    fun prune(keepIds: Set<Long>, currentPaths: Set<String>, nowMs: Long = System.currentTimeMillis()) {
        val files = dir.listFiles() ?: return
        for (f in files) {
            val m = NAME_REGEX.matchEntire(f.name) ?: continue
            val id = m.groupValues[1].toLongOrNull() ?: continue
            val age = nowMs - f.lastModified()
            when {
                id !in keepIds -> f.delete()
                m.groupValues[3] == "tmp" -> if (age > STALE_MS) f.delete()
                f.absolutePath in currentPaths -> Unit
                age > SUPERSEDED_MS -> f.delete()
            }
        }
    }

    private fun filesOf(songId: Long): List<File> =
        dir.listFiles()?.filter { f -> NAME_REGEX.matchEntire(f.name)?.let { it.groupValues[1] == songId.toString() && it.groupValues[3] == "jpg" } == true }.orEmpty()

    companion object {
        const val STALE_MS = 60_000L
        const val SUPERSEDED_MS = 24 * 60 * 60_000L

        /** `<id>.jpg` (legacy), `<id>.<stamp>.jpg` and `<id>.<random>.tmp`. */
        private val NAME_REGEX = Regex("""^(\d+)(\.[0-9a-zA-Z_-]+)?\.(jpg|tmp)$""")

        /** 16 hex chars of the SHA-256 of [bytes]. */
        fun stamp(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).take(8).joinToString("") { "%02x".format(it) }
    }
}

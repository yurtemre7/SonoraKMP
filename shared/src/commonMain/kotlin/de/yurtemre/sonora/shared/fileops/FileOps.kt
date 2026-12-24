package de.yurtemre.sonora.shared.fileops

/**
 * The few file system operations the file actions need (rename, move, trash). Paths are absolute with `/` separators.
 * Android implements it with `java.io.File`; tests use an in-memory fake, so every rule here is JVM-testable.
 * Implementations never throw: a failure is `false` / `null`.
 */
interface FileOps {
    fun exists(path: String): Boolean
    fun size(path: String): Long

    /** File and folder names directly inside [dir] (not paths); empty when [dir] is missing. */
    fun listNames(dir: String): List<String>

    /** Atomic rename on one volume. False across volumes and when [to] already exists (it is never overwritten). */
    fun rename(from: String, to: String): Boolean

    /** Copies the bytes of [from] to a new file [to]; false when [to] exists. */
    fun copy(from: String, to: String): Boolean
    fun delete(path: String): Boolean
    fun mkdirs(dir: String): Boolean

    /** Writes what changed in [dir] itself (new names) to the storage now, so that it survives a power cut. Best effort. */
    fun syncDir(dir: String) = Unit
    fun readText(path: String): String?
    fun writeText(path: String, text: String): Boolean

    /** Writes [bytes] to [path] (created or truncated). Callers that must not lose a file write to a temp name first. */
    fun writeBytes(path: String, bytes: ByteArray): Boolean

    /** SHA-256 of the content as lower-case hex; null when unreadable. */
    fun hash(path: String): String?
}

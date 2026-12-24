package de.yurtemre.sonora.shared.fileops

import java.io.Closeable
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * A file opened "rw" (no truncate, no create) through some channel; [close] releases the channel's descriptor too.
 * [reader] reads the same open file: a channel made from a descriptor through `FileOutputStream` can't read, so such
 * targets pass a `FileInputStream` channel over the same descriptor (closed with it through [release]).
 */
class OpenedFile(val channel: FileChannel, private val release: Closeable? = null, val reader: FileChannel = channel) : Closeable {
    override fun close() {
        try { channel.close() } finally { release?.close() }
    }
}

/**
 * One file as a tag write reaches it (D-121): the real path through `java.io.File`, a SAF document or a MediaStore
 * item. [id] is what the journal records (`file://…` or `content://…`); [path] is the real filesystem path.
 */
interface TagTarget {
    val id: String
    val path: String

    /** Throws [FileNotFoundException] when the file is not there (or not visible), [SecurityException] without access. */
    fun openRead(): InputStream

    /** Opens "rw" without truncating or creating. Throws like [openRead]. */
    fun openReadWrite(): OpenedFile

    /** Last-modified time in ms, or null when unknown. */
    fun lastModified(): Long?

    /** True only when the file is certainly gone (its folder can be listed and it isn't in it). */
    fun certainlyGone(): Boolean
}

/** The edited bytes did not come back as written. */
class TagWriteVerifyException(message: String) : IllegalStateException(message)

/**
 * The file no longer matches the copy the edit was made from (another app or a sync wrote it meanwhile). Thrown
 * before anything is written, so the file is left exactly as it is; the editor says to try again.
 */
class TagFileChangedException(message: String) : java.io.IOException(message)

/**
 * The one write engine for every channel (D-121). The caller has an edited private copy; this puts it into the target
 * in place, under the crash journal ([TagWriteJournalStore], D-118):
 *
 * 1. the original is backed up durably and journaled (Backup), then the entry moves to Writing;
 * 2. the target is opened "rw" (no truncate, no create: it keeps its inode, so MediaStore keeps its row and id),
 *    read back through that same descriptor and checked against the original's SHA-256 in the journal (if it changed
 *    since the copy was made, [TagFileChangedException] and nothing is written), truncated to 0, written from offset 0, truncated to the new length (no trailing bytes even where a provider ignored
 *    the first truncate) and `fsync`ed;
 * 3. the result is read back through the same channel and verified by SHA-256 before the entry and backup go.
 *
 * A failure after the open marks the entry Restoring and copies the backup back (synced, verified); if even that
 * fails the entry stays for recovery. Callers hold their per-process lock around [write], [recover] and [restoreNow].
 */
object TagWriteEngine {
    fun write(target: TagTarget, original: File, edited: File, journal: TagWriteJournalStore, onKeptForRecovery: () -> Unit = {}) {
        var entry = journal.begin(target.id, target.path, original, edited)
        var opened = false
        try {
            entry = journal.markWriting(entry)
            overwrite(target, edited, expectSha256 = entry.originalSha256) { opened = true }
            val now = digestOf(target)
            if (now?.sha256 != entry.editedSha256) {
                throw TagWriteVerifyException("write not verified: ${now?.size} of ${entry.editedSize} bytes")
            }
        } catch (t: Throwable) {
            if (!opened) {
                journal.finish(entry) // never opened, so the file is still the original
            } else {
                val restoring = runCatching { journal.markRestoring(entry) }.getOrDefault(entry)
                if (restore(target, restoring, journal.backupOf(restoring)) == RestoreOutcome.Restored) {
                    journal.finish(restoring)
                } else {
                    journal.release(restoring) // kept for recovery
                    onKeptForRecovery()
                }
            }
            throw t
        }
        journal.finish(entry)
    }

    /**
     * Copies [source] over the target in place (see the class doc). With [expectSha256], the open file is hashed first
     * and a mismatch throws [TagFileChangedException] before [onOpened] runs and before any byte changes.
     * [onOpened] runs once the target is open and about to be truncated.
     */
    fun overwrite(target: TagTarget, source: File, expectSha256: String? = null, onOpened: () -> Unit) {
        target.openReadWrite().use { f ->
            val ch = f.channel
            if (expectSha256 != null) {
                val now = TagWriteJournalStore.digest(channelInput(f.reader)).sha256
                if (now != expectSha256) throw TagFileChangedException("${target.path} changed since it was read")
            }
            onOpened()
            // The journal's evidence model: the file is empty, then written front to back (see TagWriteJournal.isPrefix).
            ch.truncate(0)
            var pos = 0L
            source.inputStream().use { input ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    val bb = ByteBuffer.wrap(buf, 0, n)
                    while (bb.hasRemaining()) pos += ch.write(bb, pos)
                }
            }
            ch.truncate(pos)
            ch.force(true)
        }
    }

    /** Reads [ch] from offset 0 with positional reads (leaves its position alone, never closes it). */
    private fun channelInput(ch: FileChannel): InputStream = object : InputStream() {
        private var pos = 0L
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            val n = ch.read(ByteBuffer.wrap(b, off, len), pos)
            if (n > 0) pos += n
            return n
        }
    }

    /** Copies [backup] back over the target and checks it against the original's hash. */
    fun restore(target: TagTarget, e: TagWriteEntry, backup: File): RestoreOutcome {
        return try {
            overwrite(target, backup) {}
            if (digestOf(target)?.sha256 == e.originalSha256) RestoreOutcome.Restored else RestoreOutcome.Failed
        } catch (_: SecurityException) {
            RestoreOutcome.NeedsGrant // never opened (e.g. a MediaStore file after a reboot): Settings › Cleanup and files asks
        } catch (_: Exception) {
            RestoreOutcome.Failed
        }
    }

    /**
     * Reads the target now for recovery: its size and hash, and whether it is a cut-off copy of the edit or the
     * original. Only reported gone when it can't be opened and is certainly not there; any other failure means "look
     * again later".
     */
    fun inspect(target: TagTarget, e: TagWriteEntry): TargetState {
        val modified = runCatching { target.lastModified() }.getOrNull()?.takeIf { it > 0 }
        val stream = try {
            target.openRead()
        } catch (_: FileNotFoundException) {
            return TargetState(exists = !runCatching { target.certainlyGone() }.getOrDefault(false))
        } catch (_: Exception) {
            return TargetState(exists = true)
        }
        return stream.use { TagWriteJournalStore.inspect(it, e, modified) }
    }

    /** Size and SHA-256 of the target, or null when it can't be read. */
    fun digestOf(target: TagTarget): TagWriteJournalStore.Digest? =
        runCatching { target.openRead().use { TagWriteJournalStore.digest(it) } }.getOrNull()

    /** Copies the target to [dest] (a private file). Throws with the cause; [dest] is deleted on failure. */
    fun copyOut(target: TagTarget, dest: File) {
        try {
            target.openRead().use { i -> dest.outputStream().use { i.copyTo(it) } }
        } catch (t: Throwable) {
            dest.delete()
            throw t
        }
    }

    /** The first [n] bytes of the target (fewer for a short file). */
    fun head(target: TagTarget, n: Int): ByteArray = target.openRead().use { input ->
        val b = ByteArray(n)
        var read = 0
        while (read < n) {
            val r = input.read(b, read, n - read)
            if (r < 0) break
            read += r
        }
        b.copyOf(read)
    }
}

/** A plain file through `java.io` / NIO (host tests, and the model of the app's DirectFile channel). */
class PlainFileTarget(private val file: File) : TagTarget {
    override val id: String get() = "file://${file.path}"
    override val path: String get() = file.path
    override fun openRead(): InputStream = file.inputStream()
    override fun openReadWrite(): OpenedFile {
        if (!file.isFile) throw FileNotFoundException("${file.path}: not found")
        return OpenedFile(FileChannel.open(file.toPath(), java.nio.file.StandardOpenOption.READ, java.nio.file.StandardOpenOption.WRITE))
    }
    override fun lastModified(): Long? = file.lastModified().takeIf { it > 0 }
    override fun certainlyGone(): Boolean = !file.exists() && file.parentFile?.let { it.isDirectory && it.canRead() } == true
}

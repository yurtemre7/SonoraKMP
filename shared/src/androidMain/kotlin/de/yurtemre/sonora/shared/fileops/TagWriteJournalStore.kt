package de.yurtemre.sonora.shared.fileops

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.Collections
import java.util.UUID

/** Syncs a directory, so a rename or a new file in it survives a power cut. Best effort. */
fun interface DirSync {
    fun sync(dir: File)

    companion object {
        /** Plain JVM: a read channel on the directory, forced. The app passes an `Os.fsync` one. */
        val Jvm = DirSync { dir -> runCatching { FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) } } }
    }
}

/** How restoring one file went. */
enum class RestoreOutcome { Restored, NeedsGrant, Failed }

/** An entry recovery could not settle by itself, and why. */
data class RepairItem(val entry: TagWriteEntry, val reason: Reason) {
    enum class Reason {
        /** Old, or changed by someone else before we wrote: the owner decides. */
        AskUser,

        /** Restoring needs a write grant the app does not hold now (MediaStore files after a reboot). */
        NeedsGrant,

        /** The file can't be read, or the restore failed: tried again on the next start. */
        Retry,
    }
}

data class RecoveryReport(val restored: List<TagWriteEntry>, val repairs: List<RepairItem>)

/**
 * The [TagWriteJournal] on disk: `<id>.json` plus `<id>.bak` (the original file) in [dir], an app-private folder that
 * survives a crash (not the cache). Every save goes through a synced temp file and a rename, followed by a directory
 * sync; the backup is synced and checked against the original's hash before the entry may move to Writing.
 *
 * One process-wide lock guards the folder, and entries of writes in progress are "live": recovery never touches a
 * live entry or its temp files. Damaged entries and backups without an entry are moved to `aside/`, never deleted.
 */
class TagWriteJournalStore(
    private val dir: File,
    private val dirSync: DirSync = DirSync.Jvm,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val aside = File(dir, ASIDE)

    /**
     * Saves the entry, copies [original] to the backup (synced, verified by hash). The entry stays in Backup until
     * [markWriting]. Throws on failure, leaving nothing behind.
     */
    fun begin(uri: String, path: String, original: File, edited: File): TagWriteEntry = synchronized(LOCK) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IllegalStateException("cannot create ${dir.path}")
        val orig = original.inputStream().use { digest(it, null) }
        val edit = edited.inputStream().use { digest(it, null) }
        val entry = TagWriteEntry(
            id = UUID.randomUUID().toString(), uri = uri, path = path,
            originalSize = orig.size, originalSha256 = orig.sha256,
            editedSize = edit.size, editedSha256 = edit.sha256, editedChunks = edit.chunks,
            phase = TagWriteEntry.Phase.Backup, startedAtMs = now(),
        )
        LIVE += entry.id
        try {
            save(entry)
            val backup = backupOf(entry)
            original.inputStream().use { input -> FileOutputStream(backup).use { out -> input.copyTo(out); out.flush(); out.fd.sync() } }
            dirSync.sync(dir)
            if (!backupMatches(entry)) throw IllegalStateException("backup does not match the original")
            entry
        } catch (t: Throwable) {
            remove(entry)
            throw t
        }
    }

    /** The backup is complete: the file may now be opened and truncated. */
    fun markWriting(entry: TagWriteEntry): TagWriteEntry = synchronized(LOCK) {
        entry.copy(phase = TagWriteEntry.Phase.Writing, writingSinceMs = now()).also(::save)
    }

    fun backupOf(entry: TagWriteEntry): File = File(dir, "${entry.id}.bak")

    /** Removes the entry and its backup (after a synced, verified write, a write that never opened the file, or a restore). */
    fun finish(entry: TagWriteEntry) = synchronized(LOCK) { remove(entry) }

    /** Keeps an unfinished entry for recovery on a later start (the write failed and so did the immediate restore). */
    fun release(entry: TagWriteEntry) = synchronized(LOCK) { LIVE -= entry.id }

    /** Moves an entry and its backup to `aside/` (kept for 30 days, never restored automatically). */
    fun setAside(entry: TagWriteEntry) = synchronized(LOCK) {
        moveAside(File(dir, "${entry.id}.json"))
        moveAside(backupOf(entry))
        LIVE -= entry.id
    }

    /** True when the backup has the original's size and hash. */
    fun backupMatches(entry: TagWriteEntry): Boolean {
        val b = backupOf(entry)
        if (!b.isFile || b.length() != entry.originalSize) return false
        return runCatching { b.inputStream().use { digest(it, null).sha256 } == entry.originalSha256 }.getOrDefault(false)
    }

    /** Entries of interrupted writes (not live); damaged entries and orphan backups go to `aside/`. */
    fun pending(): List<TagWriteEntry> = synchronized(LOCK) {
        val files = dir.listFiles().orEmpty().filter { it.isFile }
        val entries = files.filter { it.name.endsWith(".json") && it.name.removeSuffix(".json") !in LIVE }.mapNotNull { f ->
            runCatching { TagWriteJournal.decode(f.readText()) }.getOrNull() ?: run { moveAside(f); null }
        }
        val known = entries.mapTo(HashSet()) { it.id } + LIVE
        files.filter { it.name.endsWith(".bak") && it.name.removeSuffix(".bak") !in known }.forEach(::moveAside)
        // A temp entry of a save that never finished; a live write's temp file is left alone.
        files.filter { it.name.endsWith(".json.tmp") && it.name.removeSuffix(".json.tmp") !in LIVE }.forEach { it.delete() }
        aside.listFiles().orEmpty().filter { now() - it.lastModified() > TagWriteJournal.MAX_SILENT_AGE_MS }.forEach { it.delete() }
        entries
    }

    /**
     * Settles every interrupted write by [TagWriteJournal.decide]: [inspect] reads the file now, [restore] copies the
     * backup back (synced) and says how it went. Entries the table can't settle come back as [RepairItem]s.
     */
    fun recover(inspect: (TagWriteEntry) -> TargetState, restore: (TagWriteEntry, File) -> RestoreOutcome): RecoveryReport = synchronized(LOCK) {
        val restored = mutableListOf<TagWriteEntry>()
        val repairs = mutableListOf<RepairItem>()
        for (e in pending()) {
            val target = runCatching { inspect(e) }.getOrElse { TargetState(exists = true) }
            when (TagWriteJournal.decide(e, target, backupMatches(e), now())) {
                TagWriteJournal.Recovery.Drop -> remove(e)
                TagWriteJournal.Recovery.SetAside -> setAside(e)
                TagWriteJournal.Recovery.Keep -> repairs += RepairItem(e, RepairItem.Reason.Retry)
                TagWriteJournal.Recovery.AskUser -> repairs += RepairItem(e, RepairItem.Reason.AskUser)
                TagWriteJournal.Recovery.Restore -> when (runCatching { restore(e, backupOf(e)) }.getOrDefault(RestoreOutcome.Failed)) {
                    RestoreOutcome.Restored -> { remove(e); restored += e }
                    RestoreOutcome.NeedsGrant -> repairs += RepairItem(e, RepairItem.Reason.NeedsGrant)
                    RestoreOutcome.Failed -> repairs += RepairItem(e, RepairItem.Reason.Retry)
                }
            }
        }
        RecoveryReport(restored, repairs)
    }

    /** The owner chose to restore [entry] (from the repair list): copies the backup back regardless of age. */
    fun restoreNow(entry: TagWriteEntry, restore: (TagWriteEntry, File) -> RestoreOutcome): RestoreOutcome = synchronized(LOCK) {
        if (!backupMatches(entry)) return@synchronized RestoreOutcome.Failed
        runCatching { restore(entry, backupOf(entry)) }.getOrDefault(RestoreOutcome.Failed).also { if (it == RestoreOutcome.Restored) remove(entry) }
    }

    private fun remove(entry: TagWriteEntry) {
        File(dir, "${entry.id}.json").delete()
        File(dir, "${entry.id}.json.tmp").delete()
        backupOf(entry).delete()
        dirSync.sync(dir)
        LIVE -= entry.id
    }

    private fun moveAside(f: File) {
        if (!f.exists()) return
        aside.mkdirs()
        val moved = File(aside, f.name)
        // The 30 days count from when it was set aside, not from the write.
        if (f.renameTo(moved)) moved.setLastModified(now()) else f.delete()
    }

    private fun save(entry: TagWriteEntry) {
        val tmp = File(dir, "${entry.id}.json.tmp")
        FileOutputStream(tmp).use { out -> out.write(TagWriteJournal.encode(entry).toByteArray()); out.flush(); out.fd.sync() }
        if (!tmp.renameTo(File(dir, "${entry.id}.json"))) {
            tmp.delete()
            throw IllegalStateException("cannot save journal entry")
        }
        dirSync.sync(dir)
    }

    class Digest(val size: Long, val sha256: String, val chunks: List<String>, val prefixOf: Boolean)

    companion object {
        private const val ASIDE = "aside"

        /** One lock for every store over any folder: journal writes and recovery never interleave. */
        private val LOCK = Any()
        private val LIVE: MutableSet<String> = Collections.synchronizedSet(HashSet())

        /**
         * One pass over [input]: size, SHA-256, the SHA-256 of every full [TagWriteJournal.CHUNK], and (with
         * [editedChunks]) whether every full chunk equals the edited file's chunk at the same place.
         */
        fun digest(input: InputStream, editedChunks: List<String>?): Digest {
            val whole = MessageDigest.getInstance("SHA-256")
            val chunks = mutableListOf<String>()
            val buf = ByteArray(TagWriteJournal.CHUNK)
            var size = 0L
            var prefix = true
            while (true) {
                var filled = 0
                while (filled < buf.size) {
                    val n = input.read(buf, filled, buf.size - filled)
                    if (n < 0) break
                    filled += n
                }
                if (filled == 0) break
                whole.update(buf, 0, filled)
                size += filled
                if (filled == buf.size) {
                    val h = hex(MessageDigest.getInstance("SHA-256").digest(buf))
                    if (editedChunks != null && editedChunks.getOrNull(chunks.size) != h) prefix = false
                    chunks += h
                }
                if (filled < buf.size) break
            }
            return Digest(size, hex(whole.digest()), chunks, prefix)
        }

        private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    }
}

/**
 * Replaces [target] with [source] through a temp file in the target's own folder and a rename, so the target is always
 * either the old file or the complete new one (D-118, files written directly). Stale temp files of earlier crashes
 * (older than an hour) are swept first. Returns false, leaving [target] untouched, when the folder takes no temp file
 * or refuses the rename; the caller then falls back to the journaled in-place write.
 */
object AtomicFileReplace {
    private const val SUFFIX = ".sonora-tmp"
    private const val STALE_MS = 60 * 60 * 1000L

    fun replace(target: File, source: File, dirSync: DirSync = DirSync.Jvm, now: Long = System.currentTimeMillis()): Boolean {
        val parent = target.absoluteFile.parentFile ?: return false
        runCatching {
            parent.listFiles { f -> f.name.startsWith(".") && f.name.endsWith(SUFFIX) && now - f.lastModified() > STALE_MS }
                ?.forEach { it.delete() }
        }
        val tmp = File(parent, ".${target.name}.${UUID.randomUUID()}$SUFFIX")
        return try {
            source.inputStream().use { input -> FileOutputStream(tmp).use { out -> input.copyTo(out); out.flush(); out.fd.sync() } }
            if (tmp.length() != source.length()) { tmp.delete(); return false }
            if (!tmp.renameTo(target)) { tmp.delete(); return false }
            dirSync.sync(parent)
            true
        } catch (_: Exception) {
            tmp.delete()
            false
        }
    }
}

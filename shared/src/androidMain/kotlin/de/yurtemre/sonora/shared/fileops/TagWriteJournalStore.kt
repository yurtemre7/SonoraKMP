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

/** How an owner-chosen repair ([TagWriteJournalStore.restoreNow]) went. */
enum class RepairOutcome {
    /** The backup is back and verified. */
    Restored,

    /** The file already holds the original or the finished edit: nothing to restore, the entry is gone. */
    Settled,

    /** The file changed (or went away) since the owner was shown it: nothing written, listed again. */
    Changed,

    /** The write grant is missing. */
    NeedsGrant,

    /** The file can't be read, the backup is damaged, or the copy failed. */
    Failed,
}

/** An entry recovery could not settle by itself, and why; [seenSha256] is the file as the owner is shown it. */
data class RepairItem(val entry: TagWriteEntry, val reason: Reason, val seenSha256: String? = null) {
    enum class Reason {
        /** Old, changed by someone else, or no good backup: the owner decides. */
        AskUser,

        /** Restoring needs a write grant the app does not hold now (MediaStore files after a reboot). */
        NeedsGrant,

        /** The file can't be read, or the restore failed: tried again on the next start. */
        Retry,
    }
}

data class RecoveryReport(val restored: List<TagWriteEntry>, val repairs: List<RepairItem>)

/** A tag write refused because the file is already being written, or has an interrupted write still to settle. */
class TagFileBusyException(val unfinished: Boolean) : IllegalStateException(
    if (unfinished) "this file has an unfinished repair" else "this file is being written",
)

/**
 * The [TagWriteJournal] on disk: `<id>.json` plus `<id>.bak` (the original file) in [dir], an app-private folder that
 * survives a crash (not the cache). Every save goes through a synced temp file and a rename, followed by a directory
 * sync; the backup is synced and checked against the original's hash before the entry may move to Writing.
 *
 * One process-wide lock guards the folder, and entries of writes in progress are "live": recovery never touches a
 * live entry or its temp files, and [begin] refuses a file that already has an entry (live or interrupted). Damaged
 * entries and backups without an entry go to `aside/expiring/` (deleted after 30 days), entries of files that no longer
 * exist to `aside/` (kept), and entries the owner chose to keep as they are to `aside/expiring/`.
 */
class TagWriteJournalStore(
    private val dir: File,
    private val dirSync: DirSync = DirSync.Jvm,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val aside = File(dir, ASIDE)
    private val expiring = File(aside, EXPIRING)

    /**
     * Saves the entry, copies [original] to the backup (synced, verified by hash). The entry stays in Backup until
     * [markWriting]. Throws on failure, leaving nothing behind; throws [TagFileBusyException] when [uri] or [path]
     * already has an entry.
     */
    fun begin(uri: String, path: String, original: File, edited: File): TagWriteEntry = synchronized(LOCK) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IllegalStateException("cannot create ${dir.path}")
        entriesFor(uri, path).firstOrNull()?.let { throw TagFileBusyException(unfinished = it.id !in LIVE) }
        val orig = original.inputStream().use { digest(it) }
        val edit = edited.inputStream().use { digest(it) }
        val entry = TagWriteEntry(
            id = UUID.randomUUID().toString(), uri = uri, path = path,
            originalSize = orig.size, originalSha256 = orig.sha256,
            editedSize = edit.size, editedSha256 = edit.sha256, editedChunks = edit.chunks,
            phase = TagWriteEntry.Phase.Backup, startedAtMs = now(), originalChunks = orig.chunks,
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

    /** An interrupted (not live) entry for [uri] or [path], if any: a new write must wait until it is settled. */
    fun unfinishedFor(uri: String, path: String): TagWriteEntry? = synchronized(LOCK) {
        entriesFor(uri, path).firstOrNull { it.id !in LIVE }
    }

    /** The backup is complete: the file may now be opened and truncated. */
    fun markWriting(entry: TagWriteEntry): TagWriteEntry = synchronized(LOCK) {
        entry.copy(phase = TagWriteEntry.Phase.Writing, writingSinceMs = now()).also(::save)
    }

    /** The backup is about to be copied back: recorded (synced) first, so a cut-off restore is restored again. */
    fun markRestoring(entry: TagWriteEntry): TagWriteEntry = synchronized(LOCK) {
        entry.copy(phase = TagWriteEntry.Phase.Restoring, restoringSinceMs = now()).also(::save)
    }

    fun backupOf(entry: TagWriteEntry): File = File(dir, "${entry.id}.bak")

    /** Removes the entry and its backup (after a synced, verified write, a write that never opened the file, or a restore). */
    fun finish(entry: TagWriteEntry) = synchronized(LOCK) { remove(entry) }

    /** Keeps an unfinished entry for recovery on a later start (the write failed and so did the immediate restore). */
    fun release(entry: TagWriteEntry) = synchronized(LOCK) { LIVE -= entry.id }

    /**
     * Moves an entry and its backup out of the journal, never restored automatically. [expires]: deleted after 30 days
     * (the owner chose to keep the file as it is); otherwise kept until the owner clears app data.
     */
    fun setAside(entry: TagWriteEntry, expires: Boolean) = synchronized(LOCK) {
        val to = if (expires) expiring else aside
        moveTo(File(dir, "${entry.id}.json"), to)
        moveTo(backupOf(entry), to)
        dirSync.sync(dir)
        LIVE -= entry.id
    }

    /** True when the backup has the original's size and hash. */
    fun backupMatches(entry: TagWriteEntry): Boolean {
        val b = backupOf(entry)
        if (!b.isFile || b.length() != entry.originalSize) return false
        return runCatching { b.inputStream().use { digest(it).sha256 } == entry.originalSha256 }.getOrDefault(false)
    }

    /** Entries of interrupted writes (not live); damaged entries and orphan backups go to `aside/expiring/`. */
    fun pending(): List<TagWriteEntry> = synchronized(LOCK) {
        val files = dir.listFiles().orEmpty().filter { it.isFile }
        val entries = files.filter { it.name.endsWith(".json") && it.name.removeSuffix(".json") !in LIVE }.mapNotNull { f ->
            runCatching { TagWriteJournal.decode(f.readText()) }.getOrNull() ?: run { moveTo(f, expiring); null }
        }
        val known = entries.mapTo(HashSet()) { it.id } + LIVE
        files.filter { it.name.endsWith(".bak") && it.name.removeSuffix(".bak") !in known }.forEach { moveTo(it, expiring) }
        // A temp entry of a save that never finished; a live write's temp file is left alone.
        files.filter { it.name.endsWith(".json.tmp") && it.name.removeSuffix(".json.tmp") !in LIVE }.forEach { it.delete() }
        // Only orphans, damaged entries and backups the owner chose not to restore expire; nothing else is deleted.
        expiring.listFiles().orEmpty().filter { now() - it.lastModified() > TagWriteJournal.MAX_SILENT_AGE_MS }.forEach { it.delete() }
        entries
    }

    /**
     * Settles every interrupted write by [TagWriteJournal.decide]: [inspect] reads the file now, [restore] copies the
     * backup back (synced) and says how it went; the entry is marked Restoring first. Entries the table can't settle
     * come back as [RepairItem]s.
     */
    fun recover(inspect: (TagWriteEntry) -> TargetState, restore: (TagWriteEntry, File) -> RestoreOutcome): RecoveryReport = synchronized(LOCK) {
        val restored = mutableListOf<TagWriteEntry>()
        val repairs = mutableListOf<RepairItem>()
        for (e in pending()) {
            val target = runCatching { inspect(e) }.getOrElse { TargetState(exists = true) }
            when (TagWriteJournal.decide(e, target, backupMatches(e), now())) {
                TagWriteJournal.Recovery.Drop -> remove(e)
                TagWriteJournal.Recovery.SetAside -> setAside(e, expires = false)
                TagWriteJournal.Recovery.Keep -> repairs += RepairItem(e, RepairItem.Reason.Retry, target.sha256)
                TagWriteJournal.Recovery.AskUser -> repairs += RepairItem(e, RepairItem.Reason.AskUser, target.sha256)
                TagWriteJournal.Recovery.Restore -> when (val r = restoreMarked(e, restore)) {
                    RestoreOutcome.Restored -> restored += e
                    else -> repairs += RepairItem(
                        e, if (r == RestoreOutcome.NeedsGrant) RepairItem.Reason.NeedsGrant else RepairItem.Reason.Retry, target.sha256,
                    )
                }
            }
        }
        RecoveryReport(restored, repairs)
    }

    /**
     * The owner chose to restore [item] (shown in the repair list): decided again under the lock with the file as it is
     * now. The original or the finished edit settles the entry; a file that differs from what the owner was shown (or
     * is gone) is refused and listed again; otherwise the backup goes back regardless of age.
     */
    fun restoreNow(item: RepairItem, inspect: (TagWriteEntry) -> TargetState, restore: (TagWriteEntry, File) -> RestoreOutcome): RepairOutcome =
        synchronized(LOCK) {
            val e = read(item.entry.id) ?: return@synchronized RepairOutcome.Settled
            if (e.id in LIVE) return@synchronized RepairOutcome.Changed
            val t = runCatching { inspect(e) }.getOrNull() ?: return@synchronized RepairOutcome.Failed
            if (!t.exists) return@synchronized RepairOutcome.Changed
            val sha = t.sha256 ?: return@synchronized RepairOutcome.Failed
            if ((sha == e.originalSha256 && t.size == e.originalSize) || (sha == e.editedSha256 && t.size == e.editedSize)) {
                remove(e)
                return@synchronized RepairOutcome.Settled
            }
            if (sha != item.seenSha256) return@synchronized RepairOutcome.Changed
            if (!backupMatches(e)) return@synchronized RepairOutcome.Failed
            when (restoreMarked(e, restore)) {
                RestoreOutcome.Restored -> RepairOutcome.Restored
                RestoreOutcome.NeedsGrant -> RepairOutcome.NeedsGrant
                RestoreOutcome.Failed -> RepairOutcome.Failed
            }
        }

    /** Marks [e] Restoring (synced), restores, and removes it on success; a refused grant puts the phase back. */
    private fun restoreMarked(e: TagWriteEntry, restore: (TagWriteEntry, File) -> RestoreOutcome): RestoreOutcome {
        val marked = markRestoring(e)
        val r = runCatching { restore(marked, backupOf(marked)) }.getOrDefault(RestoreOutcome.Failed)
        when (r) {
            RestoreOutcome.Restored -> remove(marked)
            RestoreOutcome.NeedsGrant -> runCatching { save(e) } // the file was never opened: still what it was
            RestoreOutcome.Failed -> Unit // stays Restoring: the next start restores again if we touched it
        }
        return r
    }

    private fun read(id: String): TagWriteEntry? =
        File(dir, "$id.json").takeIf { it.isFile }?.let { runCatching { TagWriteJournal.decode(it.readText()) }.getOrNull() }

    private fun entriesFor(uri: String, path: String): List<TagWriteEntry> =
        dir.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".json") }
            .mapNotNull { runCatching { TagWriteJournal.decode(it.readText()) }.getOrNull() }
            .filter { it.uri == uri || it.path == path }

    private fun remove(entry: TagWriteEntry) {
        File(dir, "${entry.id}.json").delete()
        File(dir, "${entry.id}.json.tmp").delete()
        backupOf(entry).delete()
        dirSync.sync(dir)
        LIVE -= entry.id
    }

    private fun moveTo(f: File, to: File) {
        if (!f.exists()) return
        to.mkdirs()
        val moved = File(to, f.name)
        // Any 30 days count from when it was moved, not from the write.
        if (f.renameTo(moved)) moved.setLastModified(now())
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

    class Digest(val size: Long, val sha256: String, val chunks: List<String>)

    companion object {
        private const val ASIDE = "aside"
        private const val EXPIRING = "expiring"

        /** One lock for every store over any folder: journal writes and recovery never interleave. */
        private val LOCK = Any()
        private val LIVE: MutableSet<String> = Collections.synchronizedSet(HashSet())

        /** One pass over [input]: size, SHA-256 and the SHA-256 of every full [TagWriteJournal.CHUNK]. */
        fun digest(input: InputStream): Digest {
            val whole = MessageDigest.getInstance("SHA-256")
            val chunks = mutableListOf<String>()
            val buf = ByteArray(TagWriteJournal.CHUNK)
            var size = 0L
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
                if (filled == buf.size) chunks += hex(MessageDigest.getInstance("SHA-256").digest(buf))
                if (filled < buf.size) break
            }
            return Digest(size, hex(whole.digest()), chunks)
        }

        /** The file behind [input] as recovery sees it against [entry] (content, and whether it is a cut-off copy). */
        fun inspect(input: InputStream, entry: TagWriteEntry, modifiedMs: Long?): TargetState {
            val d = digest(input)
            return TargetState(
                exists = true, size = d.size, sha256 = d.sha256, modifiedMs = modifiedMs,
                prefixOfEdited = TagWriteJournal.isPrefix(d.size, d.chunks, entry.editedChunks, entry.editedSize),
                prefixOfOriginal = TagWriteJournal.isPrefix(d.size, d.chunks, entry.originalChunks, entry.originalSize),
            )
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

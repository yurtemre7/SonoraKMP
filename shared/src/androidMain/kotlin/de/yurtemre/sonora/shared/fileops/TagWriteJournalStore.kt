package de.yurtemre.sonora.shared.fileops

import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * The [TagWriteJournal] on disk: `<id>.json` plus `<id>.bak` (the original file) in [dir], an app-private folder that
 * survives a crash (not the cache). Writes of the entry go through a temp file and a rename, and the backup is synced
 * before the entry moves to Writing, so after a crash either the old entry or the new one is there, never half of one.
 */
class TagWriteJournalStore(private val dir: File, private val now: () -> Long = System::currentTimeMillis) {
    /** Saves the entry, copies [original] to the backup (synced), then marks the entry Writing. Throws on failure. */
    fun begin(uri: String, path: String, original: File, editedSize: Long): TagWriteEntry {
        if (!dir.isDirectory && !dir.mkdirs()) throw IllegalStateException("cannot create ${dir.path}")
        val entry = TagWriteEntry(UUID.randomUUID().toString(), uri, path, original.length(), editedSize, TagWriteEntry.Phase.Backup, now())
        save(entry)
        try {
            val backup = backupOf(entry)
            original.inputStream().use { input -> FileOutputStream(backup).use { out -> input.copyTo(out); out.fd.sync() } }
            if (backup.length() != entry.originalSize) throw IllegalStateException("backup incomplete")
            return entry.copy(phase = TagWriteEntry.Phase.Writing).also(::save)
        } catch (t: Throwable) {
            finish(entry)
            throw t
        }
    }

    fun backupOf(entry: TagWriteEntry): File = File(dir, "${entry.id}.bak")

    /** Removes the entry and its backup (after a verified write or a successful restore). */
    fun finish(entry: TagWriteEntry) {
        File(dir, "${entry.id}.json").delete()
        backupOf(entry).delete()
    }

    /** Entries of interrupted writes; damaged entries and backups without an entry are removed. */
    fun pending(): List<TagWriteEntry> {
        val files = dir.listFiles().orEmpty()
        val entries = files.filter { it.name.endsWith(".json") }.mapNotNull { f ->
            val e = runCatching { TagWriteJournal.decode(f.readText()) }.getOrNull()
            // A damaged entry was being saved in Backup phase (Writing is only saved after a full entry existed).
            if (e == null) f.delete()
            e
        }
        val ids = entries.mapTo(HashSet()) { it.id }
        files.filter { it.name.endsWith(".bak") && it.name.removeSuffix(".bak") !in ids }.forEach { it.delete() }
        files.filter { it.name.endsWith(".tmp") }.forEach { it.delete() }
        return entries
    }

    /**
     * Recovers every interrupted write: [sizeOf] reads the file's current size (null when unreadable), [restore] copies
     * the backup back over the file and returns whether that worked. A restore that fails keeps the entry and its
     * backup for the next start. Returns the entries that were restored.
     */
    fun recover(sizeOf: (TagWriteEntry) -> Long?, restore: (TagWriteEntry, File) -> Boolean): List<TagWriteEntry> {
        val restored = mutableListOf<TagWriteEntry>()
        for (e in pending()) {
            val backup = backupOf(e)
            val size = runCatching { sizeOf(e) }.getOrNull()
            when (TagWriteJournal.decide(e, size, backup.takeIf { it.isFile }?.length())) {
                TagWriteJournal.Recovery.Drop -> finish(e)
                TagWriteJournal.Recovery.Restore -> if (runCatching { restore(e, backup) }.getOrDefault(false)) {
                    finish(e)
                    restored += e
                }
                TagWriteJournal.Recovery.Keep -> Unit
            }
        }
        return restored
    }

    private fun save(entry: TagWriteEntry) {
        val tmp = File(dir, "${entry.id}.json.tmp")
        FileOutputStream(tmp).use { out -> out.write(TagWriteJournal.encode(entry).toByteArray()); out.fd.sync() }
        if (!tmp.renameTo(File(dir, "${entry.id}.json"))) {
            tmp.delete()
            throw IllegalStateException("cannot save journal entry")
        }
    }
}

/**
 * Replaces [target] with [source] through a temp file in the target's own folder and a rename, so the target is always
 * either the old file or the complete new one (D-118, files written directly). Returns false, leaving [target]
 * untouched, when the folder takes no temp file or the rename is refused; the caller then falls back to the
 * journaled in-place write.
 */
object AtomicFileReplace {
    fun replace(target: File, source: File): Boolean {
        val parent = target.absoluteFile.parentFile ?: return false
        val tmp = File(parent, ".${target.name}.sonora-tmp")
        return try {
            source.inputStream().use { input -> FileOutputStream(tmp).use { out -> input.copyTo(out); out.fd.sync() } }
            if (tmp.length() != source.length()) { tmp.delete(); return false }
            if (tmp.renameTo(target)) true else { tmp.delete(); false }
        } catch (_: Exception) {
            tmp.delete()
            false
        }
    }
}

package de.yurtemre.sonora.shared.fileops

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One in-place tag write in progress (D-118 crash safety, D-121 engine). Every tag write overwrites the file where it is
 * (opened "rw", truncated, rewritten from offset 0) and is journaled: the entry is saved, a durable backup of the
 * original is made next to it (app files, not the cache), the entry moves to [Phase.Writing], and only then is the
 * file opened and truncated. A synced, verified write deletes both. After a crash or process death the entry tells the
 * next app start what to do with the file ([TagWriteJournal.decide]), by content, never by size alone.
 */
@Serializable
data class TagWriteEntry(
    val id: String,
    /** The written target (`file://...`, a SAF document or a MediaStore item URI). */
    val uri: String,
    val path: String,
    val originalSize: Long,
    val originalSha256: String,
    val editedSize: Long,
    val editedSha256: String,
    /** SHA-256 of every full [TagWriteJournal.CHUNK] of the edited file, to tell a cut-off write from another change. */
    val editedChunks: List<String> = emptyList(),
    val phase: Phase = Phase.Backup,
    val startedAtMs: Long = 0,
    /** When the entry moved to [Phase.Writing], just before the file was opened (0 before). */
    val writingSinceMs: Long = 0,
    /** SHA-256 of every full chunk of the original, to tell a cut-off restore from another change. */
    val originalChunks: List<String> = emptyList(),
    /** When the entry moved to [Phase.Restoring], just before the backup was copied back (0 before). */
    val restoringSinceMs: Long = 0,
) {
    @Serializable
    enum class Phase {
        /** The backup is being made; the file itself has not been opened for writing. */
        Backup,

        /** The backup is complete and the file is being overwritten. */
        Writing,

        /** The backup is being copied back over the file (after a failed write, or by recovery). */
        Restoring,
    }
}

/** What recovery saw of the written file now. */
data class TargetState(
    val exists: Boolean,
    val size: Long? = null,
    /** Null when the file exists but can't be read now. */
    val sha256: String? = null,
    /** The file is a cut-off copy of the edit ([TagWriteJournal.isPrefix]). */
    val prefixOfEdited: Boolean = false,
    val modifiedMs: Long? = null,
    /** The file is a cut-off copy of the original ([TagWriteJournal.isPrefix]). */
    val prefixOfOriginal: Boolean = false,
)

object TagWriteJournal {
    /** 64 KiB: a re-tag by another app changes the first chunk, so it never passes as a cut-off write of ours. */
    const val CHUNK = 1 shl 16

    /** Entries older than this are never restored silently: the owner is asked. */
    const val MAX_SILENT_AGE_MS = 30L * 24 * 60 * 60 * 1000

    /** File system timestamps are coarse (FAT: 2 s). */
    private const val CLOCK_SLACK_MS = 2_000L

    private val json = Json { ignoreUnknownKeys = true }

    fun encode(entry: TagWriteEntry): String = json.encodeToString(TagWriteEntry.serializer(), entry)

    /** Null for a damaged entry. */
    fun decode(text: String): TagWriteEntry? = runCatching { json.decodeFromString(TagWriteEntry.serializer(), text) }.getOrNull()

    /**
     * True when a file of [size] bytes whose full chunks hash to [chunks] is a cut-off copy of a file of [fullSize] bytes
     * with [reference] chunk hashes: shorter, and every full chunk equal. A file with no full chunk only counts when it
     * is empty (truncated, nothing written yet); a short non-empty one gives no evidence and is not a prefix.
     * The bytes after the last full chunk are not compared (a write goes front to back; the modified time must also
     * say we touched it).
     */
    fun isPrefix(size: Long, chunks: List<String>, reference: List<String>, fullSize: Long): Boolean {
        if (size >= fullSize) return false
        if (size == 0L) return true
        if (chunks.isEmpty()) return false
        return chunks.indices.all { reference.getOrNull(it) == chunks[it] }
    }

    enum class Recovery {
        /** The file holds the original or the finished edit: drop the entry and its backup. */
        Drop,

        /** Our own write or restore was cut off: copy the backup back over the file, then drop the entry. */
        Restore,

        /** Anything else that differs (changed by someone else, old, no good backup): the owner decides. */
        AskUser,

        /** The file no longer exists: never re-created; entry and backup are moved aside (kept, not deleted). */
        SetAside,

        /** The file can't be read now: keep everything and look again later. */
        Keep,
    }

    /**
     * The decision table. [backupOk]: the backup has the original's size and hash. A file that no longer exists is
     * never re-created. Only our own cut-off write (a prefix of the edit, modified since the write began) or our own
     * cut-off restore (a prefix of the original, or modified since the restore began) is restored without asking, and
     * only within [MAX_SILENT_AGE_MS]; every other difference goes to the owner, never silently aside.
     */
    fun decide(entry: TagWriteEntry, target: TargetState, backupOk: Boolean, nowMs: Long): Recovery {
        if (!target.exists) return Recovery.SetAside
        val sha = target.sha256 ?: return Recovery.Keep
        val size = target.size ?: return Recovery.Keep
        if (sha == entry.originalSha256 && size == entry.originalSize) return Recovery.Drop
        if (sha == entry.editedSha256 && size == entry.editedSize) return Recovery.Drop
        if (!backupOk) return Recovery.AskUser
        if (nowMs - entry.startedAtMs > MAX_SILENT_AGE_MS) return Recovery.AskUser
        val ours = when (entry.phase) {
            // Never opened by us, yet different: someone else changed it.
            TagWriteEntry.Phase.Backup -> false
            TagWriteEntry.Phase.Writing -> touchedSince(target, entry.writingSinceMs) && target.prefixOfEdited
            TagWriteEntry.Phase.Restoring -> touchedSince(target, entry.restoringSinceMs) || target.prefixOfOriginal
        }
        return if (ours) Recovery.Restore else Recovery.AskUser
    }

    /** Modified at or after [sinceMs] (unknown times count as touched; the content check still applies). */
    private fun touchedSince(target: TargetState, sinceMs: Long): Boolean =
        target.modifiedMs == null || target.modifiedMs <= 0 || target.modifiedMs >= sinceMs - CLOCK_SLACK_MS
}

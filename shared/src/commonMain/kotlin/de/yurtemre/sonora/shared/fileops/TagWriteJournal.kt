package de.yurtemre.sonora.shared.fileops

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One in-place tag write in progress (D-118 crash safety). A write that has to overwrite the file where it is (a
 * MediaStore URI opened with "rwt", which truncates first) is journaled: the entry is saved, a durable backup of the
 * original is made next to it (app files, not the cache), the entry moves to [Phase.Writing], and only then is the
 * file opened and truncated. A synced, verified write deletes both. After a crash or process death the entry tells the
 * next app start what to do with the file ([TagWriteJournal.decide]), by content, never by size alone.
 */
@Serializable
data class TagWriteEntry(
    val id: String,
    /** The written URI (`content://media/...` or `file://...`). */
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
) {
    @Serializable
    enum class Phase {
        /** The backup is being made; the file itself has not been opened for writing. */
        Backup,

        /** The backup is complete and the file is being overwritten. */
        Writing,
    }
}

/** What recovery saw of the written file now. */
data class TargetState(
    val exists: Boolean,
    val size: Long? = null,
    /** Null when the file exists but can't be read now. */
    val sha256: String? = null,
    /** Every full chunk read equals the edited file's chunk at the same place (a cut-off "rwt" write is a prefix). */
    val prefixOfEdited: Boolean = false,
    val modifiedMs: Long? = null,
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

    enum class Recovery {
        /** The file holds the original or the finished edit: drop the entry and its backup. */
        Drop,

        /** The write was cut off: copy the backup back over the file, then drop the entry. */
        Restore,

        /** Restoring could undo someone else's change, or the entry is old: ask the owner first. */
        AskUser,

        /** Don't restore (the file is gone, changed since, or no good backup): move entry and backup aside. */
        SetAside,

        /** The file can't be read now: keep everything and look again later. */
        Keep,
    }

    /**
     * The decision table. [backupOk]: the backup has the original's size and hash. A file that no longer exists is
     * never re-created; a file that holds neither the original nor a prefix of the edit was changed by someone else
     * and is left alone.
     */
    fun decide(entry: TagWriteEntry, target: TargetState, backupOk: Boolean, nowMs: Long): Recovery {
        if (!target.exists) return Recovery.SetAside
        val sha = target.sha256 ?: return Recovery.Keep
        if (sha == entry.originalSha256 && target.size == entry.originalSize) return Recovery.Drop
        if (sha == entry.editedSha256 && target.size == entry.editedSize) return Recovery.Drop
        if (!backupOk) return Recovery.SetAside
        // Never opened by us, yet different: someone else changed it. Only the owner can say which copy is right.
        if (entry.phase == TagWriteEntry.Phase.Backup) return Recovery.AskUser
        val size = target.size ?: return Recovery.Keep
        val cutOff = size < entry.editedSize && target.prefixOfEdited
        val touchedByUs = target.modifiedMs == null || target.modifiedMs <= 0 ||
            target.modifiedMs >= entry.writingSinceMs - CLOCK_SLACK_MS
        if (!cutOff || !touchedByUs) return Recovery.SetAside
        return if (nowMs - entry.startedAtMs > MAX_SILENT_AGE_MS) Recovery.AskUser else Recovery.Restore
    }
}

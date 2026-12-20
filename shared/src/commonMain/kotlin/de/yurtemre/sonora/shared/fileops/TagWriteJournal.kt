package de.yurtemre.sonora.shared.fileops

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One in-place tag write in progress (D-118 crash safety). A write that has to overwrite the file where it is (a
 * MediaStore URI opened with "wt", which truncates first) is journaled: the entry is saved, a durable backup of the
 * original is made next to it (app files, not the cache), the entry moves to [Phase.Writing], and only then is the
 * file truncated. A verified write deletes both. After a crash or process death the entry tells the next app start
 * whether the file has to be put back ([TagWriteJournal.decide]).
 */
@Serializable
data class TagWriteEntry(
    val id: String,
    /** The written URI (`content://media/...` or `file://...`). */
    val uri: String,
    val path: String,
    val originalSize: Long,
    val editedSize: Long,
    val phase: Phase = Phase.Backup,
    val startedAtMs: Long = 0,
) {
    @Serializable
    enum class Phase {
        /** The backup is being made; the file itself has not been touched yet. */
        Backup,

        /** The backup is complete and the file is being overwritten. */
        Writing,
    }
}

object TagWriteJournal {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(entry: TagWriteEntry): String = json.encodeToString(TagWriteEntry.serializer(), entry)

    /** Null for a damaged entry (a crash while the entry itself was written). */
    fun decode(text: String): TagWriteEntry? = runCatching { json.decodeFromString(TagWriteEntry.serializer(), text) }.getOrNull()

    enum class Recovery {
        /** The file was never touched, or the write finished: drop the entry and its backup. */
        Drop,

        /** The write was interrupted: copy the backup back over the file, then drop the entry. */
        Restore,

        /** The file is damaged but no complete backup exists, or the file can't be checked now: keep everything. */
        Keep,
    }

    /**
     * What to do with [entry] after an interrupted run. [targetSize] is the file's current size (null when it can't
     * be read), [backupSize] the backup's (null when missing). A partial "wt" write is always shorter than the
     * edited file, so in [TagWriteEntry.Phase.Writing] only a file of exactly the edited size counts as finished.
     */
    fun decide(entry: TagWriteEntry, targetSize: Long?, backupSize: Long?): Recovery {
        if (entry.phase == TagWriteEntry.Phase.Backup) return Recovery.Drop // truncation only starts after Writing
        if (targetSize != null && targetSize == entry.editedSize) return Recovery.Drop
        return if (backupSize != null && backupSize == entry.originalSize) Recovery.Restore else Recovery.Keep
    }
}

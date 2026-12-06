package de.yurtemre.sonora.shared.fileops

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One file inside a trash item: where it came from and the name it has in the trash folder. */
@Serializable
data class TrashedFile(val originalPath: String, val storedName: String, val sizeBytes: Long)

/**
 * One deleted song with the sidecars that went with it. Kept in its own folder `<trash>/<id>/` next to `meta.json`.
 * [title] is what the list shows (the audio file name).
 */
@Serializable
data class TrashEntry(val id: String, val title: String, val trashedAtMs: Long, val files: List<TrashedFile>) {
    /** Path of the audio file (always the first entry). */
    val audioPath: String get() = files.first().originalPath
    val sizeBytes: Long get() = files.sumOf { it.sizeBytes }
}

/** The 30-day retention of the app trash. Pure. */
object TrashPolicy {
    const val RETENTION_DAYS = 30
    private const val DAY_MS = 24L * 60 * 60 * 1000
    const val RETENTION_MS = RETENTION_DAYS * DAY_MS

    fun expiresAtMs(entry: TrashEntry): Long = entry.trashedAtMs + RETENTION_MS

    /** Expired exactly when 30 full days have passed. A clock set back never expires anything (negative age). */
    fun isExpired(entry: TrashEntry, nowMs: Long): Boolean = nowMs - entry.trashedAtMs >= RETENTION_MS

    /** Whole days left, rounded up, so "1 day" still shows during the last day; 0 once expired. */
    fun daysLeft(entry: TrashEntry, nowMs: Long): Int {
        val left = expiresAtMs(entry) - nowMs
        if (left <= 0) return 0
        return ((left + DAY_MS - 1) / DAY_MS).toInt().coerceAtMost(RETENTION_DAYS)
    }

    fun expired(entries: List<TrashEntry>, nowMs: Long): List<TrashEntry> = entries.filter { isExpired(it, nowMs) }

    /** Newest deletion first. */
    fun sorted(entries: List<TrashEntry>): List<TrashEntry> = entries.sortedByDescending { it.trashedAtMs }

    private val json = Json { ignoreUnknownKeys = true }

    fun encode(entry: TrashEntry): String = json.encodeToString(TrashEntry.serializer(), entry)

    /** Null for a damaged or empty meta file. */
    fun decode(text: String): TrashEntry? =
        try { json.decodeFromString(TrashEntry.serializer(), text).takeIf { it.files.isNotEmpty() } } catch (_: Exception) { null }
}

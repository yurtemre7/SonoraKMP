package de.yurtemre.sonora.shared.repo.api

import de.yurtemre.sonora.shared.library.notes.LinerNote
import kotlinx.coroutines.flow.Flow

/** Private time-anchored notes per song (roadmap rank 43). Leave the device only in the user's own backups and device sync (BAK-07). */
interface LinerNoteRepository {
    /** The notes of [songId], ordered by position. */
    fun notes(songId: Long): Flow<List<LinerNote>>

    /**
     * Adds a note at [positionMs] (file time). [filePath] enables the D-49 relink. [durationMs] clamps the position.
     * Returns the new id, or null when the text is empty / too long or the song already holds the maximum.
     */
    suspend fun add(songId: Long, filePath: String, positionMs: Long, text: String, durationMs: Long, nowMs: Long): Long?

    /** Changes position and text of a note; false when the input is invalid or the note is gone. */
    suspend fun update(id: Long, positionMs: Long, text: String, durationMs: Long): Boolean

    suspend fun delete(id: Long)

    suspend fun clearAll()
}

package de.yurtemre.sonora.shared.repo.api

import de.yurtemre.sonora.shared.model.DropMarks
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongShape
import kotlinx.coroutines.flow.Flow

/** What the background analysis found about how a song runs over time (D-167). */
interface SongShapeRepository {
    /**
     * Null until the song was analysed, and again once its file changed, unless the user marked drops. A podcast has no moments: they are about music,
     * and a jingle is no drop. Positions are file time, also for a track of a CUE sheet ([SongShape.momentsIn]).
     */
    fun shape(song: Song): Flow<SongShape?>

    /** The user says that [positionMs] (file time) is a drop, or that the one there is none ([DropMarks]). */
    suspend fun setDrop(song: Song, positionMs: Long, isDrop: Boolean)

    /** Forgets all of the user's marks. */
    suspend fun clearMarks()
}

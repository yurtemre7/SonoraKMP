package de.yurtemre.sonora.shared.repo.api

import de.yurtemre.sonora.shared.model.SongEffects
import kotlinx.coroutines.flow.Flow

/** Sound effects saved for single songs (PLAY-33). Other songs are absent from the map. In backups and device sync (BAK-07). */
interface SongEffectsRepository {
    val effects: Flow<Map<Long, SongEffects>>

    /** [filePath] enables the D-49 relink. */
    suspend fun save(songId: Long, filePath: String, effects: SongEffects)
    suspend fun reset(songId: Long)
    suspend fun clearAll()
}

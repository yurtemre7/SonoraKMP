package de.yurtemre.sonora.shared.repo.api

import kotlinx.coroutines.flow.Flow

/** Star ratings (roadmap rank 38). Unrated songs are absent from the map. In backups and device sync (BAK-07). */
interface RatingsRepository {
    /** songId → 1..5. */
    val ratings: Flow<Map<Long, Int>>

    /** Sets the rating (1..5, clamped); 0 clears it. [filePath] enables the D-49 relink. */
    suspend fun setRating(songId: Long, filePath: String, rating: Int)
    suspend fun clearAll()
}

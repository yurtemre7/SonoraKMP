package de.yurtemre.sonora.shared.repo.impl

import de.yurtemre.sonora.shared.db.SongRatingEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.library.SmartRules
import de.yurtemre.sonora.shared.repo.api.RatingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RatingsRepositoryImpl(db: SonoraDatabase) : RatingsRepository {
    private val dao = db.ratingDao()

    override val ratings: Flow<Map<Long, Int>> = dao.observeAll().map { l -> l.associate { it.songId to it.rating } }

    override suspend fun setRating(songId: Long, filePath: String, rating: Int) {
        val r = rating.coerceIn(0, SmartRules.MAX_RATING)
        if (r == 0) dao.delete(songId) else dao.upsert(SongRatingEntity(songId, filePath, r))
    }

    override suspend fun clearAll() = dao.clearAll()
}

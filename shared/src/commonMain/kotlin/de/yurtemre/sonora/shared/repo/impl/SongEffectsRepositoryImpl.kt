package de.yurtemre.sonora.shared.repo.impl

import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.db.toEntity
import de.yurtemre.sonora.shared.db.toModel
import de.yurtemre.sonora.shared.model.SongEffects
import de.yurtemre.sonora.shared.repo.api.SongEffectsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class SongEffectsRepositoryImpl(db: SonoraDatabase) : SongEffectsRepository {
    private val dao = db.songEffectsDao()

    override val effects: Flow<Map<Long, SongEffects>> = dao.observeAll().map { l -> l.associate { it.songId to it.toModel() } }

    override suspend fun save(songId: Long, filePath: String, effects: SongEffects) =
        dao.upsert(effects.sanitized().toEntity(songId, filePath))

    override suspend fun reset(songId: Long) = dao.delete(songId)

    override suspend fun clearAll() = dao.clearAll()
}

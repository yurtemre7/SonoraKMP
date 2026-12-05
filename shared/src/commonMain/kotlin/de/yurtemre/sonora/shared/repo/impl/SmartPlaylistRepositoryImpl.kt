package de.yurtemre.sonora.shared.repo.impl

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import de.yurtemre.sonora.shared.db.SmartPlaylistEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.library.SmartPlaylist
import de.yurtemre.sonora.shared.library.SmartRulesJson
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.SmartPlaylistRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class SmartPlaylistRepositoryImpl(private val db: SonoraDatabase, private val clock: Clock) : SmartPlaylistRepository {
    private val dao = db.smartPlaylistDao()

    override val playlists: Flow<List<SmartPlaylist>> = dao.observeAll().map { rows ->
        rows.map { SmartPlaylist(it.id, it.name, it.matchAll, SmartRulesJson.decode(it.rulesJson), it.createdAtMs) }
    }

    override suspend fun save(list: SmartPlaylist): SmartPlaylist = db.useWriterConnection { c ->
        c.immediateTransaction {
            val existing = list.id.takeIf { it.isNotBlank() }?.let { dao.get(it) }
            val now = clock.nowMs()
            val name = list.name.trim()
            val stored = if (existing != null) {
                list.copy(name = name, createdAtMs = existing.createdAtMs)
            } else {
                var id = now
                while (dao.get(id.toString()) != null) id++
                list.copy(id = id.toString(), name = name, createdAtMs = now)
            }
            dao.upsert(
                SmartPlaylistEntity(
                    id = stored.id,
                    name = stored.name,
                    matchAll = stored.matchAll,
                    rulesJson = SmartRulesJson.encode(stored.rules),
                    createdAtMs = stored.createdAtMs,
                    position = existing?.position ?: (dao.maxPosition() + 1),
                ),
            )
            stored
        }
    }

    override suspend fun delete(id: String) = dao.delete(id)

    override suspend fun clearAll() = dao.clearAll()
}

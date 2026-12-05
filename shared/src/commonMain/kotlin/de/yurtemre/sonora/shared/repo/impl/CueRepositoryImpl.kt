package de.yurtemre.sonora.shared.repo.impl

import de.yurtemre.sonora.shared.db.SongCueEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.library.cue.CuePoints
import de.yurtemre.sonora.shared.library.cue.CueRange
import de.yurtemre.sonora.shared.library.cue.CueSource
import de.yurtemre.sonora.shared.repo.api.CueRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class CueRepositoryImpl(db: SonoraDatabase) : CueRepository {
    private val dao = db.cueDao()

    override val userCues: Flow<Map<Long, CueRange>> = dao.observeAll().map { l -> l.toUserMap() }

    override suspend fun userCues(songIds: List<Long>): Map<Long, CueRange> =
        // SQLite caps bound variables; queue windows are small but a caller may ask for many songs.
        songIds.distinct().chunked(500).flatMap { dao.getByIds(it) }.toUserMap()

    override suspend fun setUserCue(songId: Long, filePath: String, range: CueRange?) {
        val r = CuePoints.clipOf(range, durationMs = 0)
        if (r == null) dao.delete(songId)
        else dao.upsert(SongCueEntity(songId, filePath, r.startMs, r.endMs, CueSource.User.storage))
    }

    override suspend fun clearAll() = dao.clearAll()

    private fun List<SongCueEntity>.toUserMap(): Map<Long, CueRange> =
        filter { CueSource.fromStorage(it.source) == CueSource.User }.associate { it.songId to CueRange(it.startMs, it.endMs) }
}

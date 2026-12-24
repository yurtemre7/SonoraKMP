package de.yurtemre.sonora.shared.db

import de.yurtemre.sonora.shared.audio.loudness.LoudnessStore
import de.yurtemre.sonora.shared.model.AnalysisInfo
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.Song

/**
 * [LoudnessStore] over `songs.r128_*` and `songs.bpm / bpm_confidence / energy / analysis_state`; writes are guarded by
 * path, size and mtime (see [SongDao.writeR128Result], [SongDao.writeAnalysisResult]).
 */
class DaoLoudnessStore(private val dao: SongDao) : LoudnessStore {
    override suspend fun pending(limit: Int): List<Song> = dao.getPendingScan(limit).map { it.toModel() }

    override suspend fun write(song: Song, loudness: R128Info?, analysis: AnalysisInfo?): Boolean =
        dao.writeScanResult(song.toEntity(), loudness, analysis)
}

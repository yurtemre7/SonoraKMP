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

    override suspend fun write(song: Song, loudness: R128Info?, analysis: AnalysisInfo?): Boolean {
        var ok = true
        if (loudness != null) {
            ok = dao.writeR128Result(
                id = song.id, filePath = song.filePath, fileSize = song.fileSize, modifiedMs = song.lastModifiedMs,
                lufs = loudness.trackLufs, peak = loudness.peak, blocks = loudness.blocks, state = loudness.state,
                sig = loudness.fileSig,
            ) > 0
        }
        if (analysis != null) {
            ok = dao.writeAnalysisResult(
                id = song.id, filePath = song.filePath, fileSize = song.fileSize, modifiedMs = song.lastModifiedMs,
                bpm = analysis.bpm, confidence = analysis.bpmConfidence, energy = analysis.energy, state = analysis.state,
            ) > 0 && ok
        }
        return ok
    }
}

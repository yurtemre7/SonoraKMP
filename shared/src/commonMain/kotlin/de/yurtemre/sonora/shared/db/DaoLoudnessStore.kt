package de.yurtemre.sonora.shared.db

import de.yurtemre.sonora.shared.audio.loudness.LoudnessStore
import de.yurtemre.sonora.shared.model.AnalysisInfo
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongMoment
import de.yurtemre.sonora.shared.model.SongShape

/**
 * [LoudnessStore] over `songs.r128_*` and `songs.bpm / bpm_confidence / energy / analysis_state`; writes are guarded by
 * path, size and mtime; shapes go to `song_shapes` (see [SongDao.writeR128Result], [SongDao.writeAnalysisResult]).
 */
class DaoLoudnessStore(private val dao: SongDao, private val shapes: SongShapeDao) : LoudnessStore {
    override suspend fun pending(limit: Int): List<Song> = dao.getPendingAnalysis(limit).map { it.toModel() }

    override suspend fun pendingLoudness(limit: Int): List<Song> = dao.getPendingLoudness(limit).map { it.toModel() }

    override suspend fun write(song: Song, loudness: R128Info?, analysis: AnalysisInfo?): Boolean =
        dao.writeScanResult(song.toEntity(), loudness, analysis)

    override suspend fun withoutShape(songs: List<Song>): Set<Long> {
        val known = shapes.known(songs.map { it.filePath }).toSet()
        return songs.filter { it.filePath !in known }.mapTo(HashSet()) { it.id }
    }

    override suspend fun current(song: Song): Song? = dao.getById(song.id)?.toModel()?.takeIf {
        it.filePath == song.filePath && it.fileSize == song.fileSize && it.lastModifiedMs == song.lastModifiedMs
    }

    override suspend fun wantsShape(song: Song): Boolean {
        val row = shapes.get(song.filePath) ?: return true
        return row.bands == null || row.fileSig != R128Info.fileSig(song.fileSize, song.lastModifiedMs) || song.filePath !in shapes.known(listOf(song.filePath))
    }

    override suspend fun writeShape(song: Song, shape: SongShape) = shapes.upsert(
        SongShapeEntity(song.filePath, R128Info.fileSig(song.fileSize, song.lastModifiedMs), "$SHAPE_VERSION," + SongMoment.encode(shape.moments), shape.lengthMs, shape.bands),
    )
}

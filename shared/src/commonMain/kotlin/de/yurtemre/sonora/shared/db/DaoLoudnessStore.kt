package de.yurtemre.sonora.shared.db

import de.yurtemre.sonora.shared.audio.loudness.LoudnessStore
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.Song

/** [LoudnessStore] over `songs.r128_*`; writes are guarded by path, size and mtime (see [SongDao.writeR128Result]). */
class DaoLoudnessStore(private val dao: SongDao) : LoudnessStore {
    override suspend fun pending(limit: Int): List<Song> = dao.getPendingR128(limit).map { it.toModel() }

    override suspend fun write(song: Song, info: R128Info): Boolean =
        dao.writeR128Result(
            id = song.id, filePath = song.filePath, fileSize = song.fileSize, modifiedMs = song.lastModifiedMs,
            lufs = info.trackLufs, peak = info.peak, blocks = info.blocks, state = info.state, sig = info.fileSig,
        ) > 0
}

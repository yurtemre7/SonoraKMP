package de.yurtemre.sonora.shared.repo.impl

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.fileops.PathRemapper

/**
 * After a file was renamed (or later moved) its path changes: this re-points favorites, playlist entries, stats,
 * ratings, cues, liner notes, CUE tracks and the library row to the new path in one Room transaction, reusing the
 * D-49 relink rules (see `RelinkDao.remapPath`). The caller rescans afterwards.
 */
class PathRemapRepository(
    private val db: SonoraDatabase,
    private val onRemapped: (Map<String, String>) -> Unit = {},
) : PathRemapper {
    override suspend fun remap(oldToNew: Map<String, String>) {
        if (oldToNew.isEmpty()) return
        db.useWriterConnection { c ->
            c.immediateTransaction {
                val dao = db.relinkDao()
                dao.remapPaths(oldToNew)
                // A scan may have listed the file at its new path already, under another id.
                dao.relinkAll(dao.songPaths().associate { it.id to it.filePath })
            }
        }
        runCatching { onRemapped(oldToNew) }
    }
}

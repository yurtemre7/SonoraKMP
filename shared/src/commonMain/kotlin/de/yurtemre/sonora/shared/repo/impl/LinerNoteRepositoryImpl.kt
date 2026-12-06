package de.yurtemre.sonora.shared.repo.impl

import de.yurtemre.sonora.shared.db.LinerNoteEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.library.notes.LinerNote
import de.yurtemre.sonora.shared.library.notes.LinerNotes
import de.yurtemre.sonora.shared.repo.api.LinerNoteRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class LinerNoteRepositoryImpl(db: SonoraDatabase) : LinerNoteRepository {
    private val dao = db.linerNoteDao()

    override fun notes(songId: Long): Flow<List<LinerNote>> =
        dao.observe(songId).map { rows -> rows.map { LinerNote(it.id, it.songId, it.positionMs, it.text, it.createdAt) } }

    override suspend fun add(songId: Long, filePath: String, positionMs: Long, text: String, durationMs: Long, nowMs: Long): Long? {
        val ok = LinerNotes.check(text, positionMs, durationMs) as? LinerNotes.Check.Ok ?: return null
        if (dao.count(songId) >= LinerNotes.MAX_PER_SONG) return null
        return dao.insert(LinerNoteEntity(songId = songId, filePath = filePath, positionMs = ok.positionMs, text = ok.text, createdAt = nowMs))
    }

    override suspend fun update(id: Long, positionMs: Long, text: String, durationMs: Long): Boolean {
        val ok = LinerNotes.check(text, positionMs, durationMs) as? LinerNotes.Check.Ok ?: return false
        if (dao.get(id) == null) return false
        dao.update(id, ok.positionMs, ok.text)
        return true
    }

    override suspend fun delete(id: Long) = dao.delete(id)

    override suspend fun clearAll() = dao.clearAll()
}

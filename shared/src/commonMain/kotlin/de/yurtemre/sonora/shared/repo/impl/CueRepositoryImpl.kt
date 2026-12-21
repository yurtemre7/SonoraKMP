package de.yurtemre.sonora.shared.repo.impl

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import de.yurtemre.sonora.shared.db.SongCueEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.library.cue.CuePoints
import de.yurtemre.sonora.shared.library.cue.CueRange
import de.yurtemre.sonora.shared.library.cue.CueSource
import de.yurtemre.sonora.shared.library.cue.CueSuggestions
import de.yurtemre.sonora.shared.stats.PlayEndReason
import de.yurtemre.sonora.shared.repo.api.CueAccept
import de.yurtemre.sonora.shared.repo.api.CueRepository
import de.yurtemre.sonora.shared.repo.api.CueSubject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class CueRepositoryImpl(private val db: SonoraDatabase) : CueRepository {
    private val dao = db.cueDao()
    private val events = db.playEventDao()

    override val userCues: Flow<Map<Long, CueRange>> = dao.observeAll().map { l -> l.toUserMap() }

    override suspend fun userCues(songIds: List<Long>): Map<Long, CueRange> =
        // SQLite caps bound variables; queue windows are small but a caller may ask for many songs.
        songIds.distinct().chunked(500).flatMap { dao.getByIds(it) }.toUserMap()

    override suspend fun setUserCue(songId: Long, filePath: String, range: CueRange?) {
        val r = CuePoints.clipOf(range, durationMs = 0)
        if (r == null) dao.delete(songId)
        else dao.upsert(SongCueEntity(songId, filePath, r.startMs, r.endMs, CueSource.User.storage))
    }

    override suspend fun suggestedStart(songId: Long, filePath: String, durationMs: Long): Long? {
        val existing = dao.get(songId)
        if (existing != null) {
            return if (CueSource.fromStorage(existing.source) == CueSource.Suggested) existing.startMs else null
        }
        val skips = events.endPositions(songId, PlayEndReason.Skipped.code, CueSuggestions.MAX_EVENTS)
        val start = CueSuggestions.suggestStart(skips, durationMs) ?: return null
        dao.upsert(SongCueEntity(songId, filePath, start, null, CueSource.Suggested.storage))
        return start
    }

    override suspend fun suggestedStarts(songs: List<CueSubject>): Map<Long, Long> {
        val bySong = songs.filter { it.songId >= 0 }.associateBy { it.songId }
        if (bySong.isEmpty()) return emptyMap()
        val out = LinkedHashMap<Long, Long>()
        for (row in dao.getBySource(CueSource.Suggested.storage)) {
            if (row.songId in bySong) out[row.songId] = row.startMs
        }
        // Only library songs are read, in chunks under SQLite's bound-variable limit. Each chunk is grouped by song,
        // newest first within a song, and ids never repeat across chunks: walk each run once, keep its newest events.
        val rows = bySong.keys.chunked(BULK_CHUNK).flatMap { events.endPositionsWithoutCue(PlayEndReason.Skipped.code, it) }
        val fresh = ArrayList<SongCueEntity>()
        var i = 0
        while (i < rows.size) {
            val id = rows[i].songId
            var end = i
            while (end < rows.size && rows[end].songId == id) end++
            val subject = bySong[id]
            if (subject != null) {
                val positions = rows.subList(i, minOf(end, i + CueSuggestions.MAX_EVENTS)).map { it.endPositionMs }
                CueSuggestions.suggestStart(positions, subject.durationMs)?.let { start ->
                    out[id] = start
                    fresh += SongCueEntity(id, subject.filePath, start, null, CueSource.Suggested.storage)
                }
            }
            i = end
        }
        // Insert-or-ignore: a cue the user set while this ran is never replaced by a suggestion.
        if (fresh.isNotEmpty()) dao.insertAllIgnoring(fresh)
        return out
    }

    override suspend fun acceptSuggestion(songId: Long, filePath: String) {
        val row = dao.get(songId) ?: return
        acceptSuggestion(songId, filePath, row.startMs)
    }

    override suspend fun acceptSuggestion(songId: Long, filePath: String, startMs: Long): Boolean {
        val row = dao.get(songId) ?: return false
        if (CueSource.fromStorage(row.source) != CueSource.Suggested) return false
        setUserCue(songId, filePath, CueRange(startMs.coerceAtLeast(CuePoints.MIN_CLIP_MS), null))
        return true
    }

    override suspend fun acceptSuggestions(items: List<CueAccept>): Set<Long> {
        if (items.isEmpty()) return emptySet()
        // One write transaction: all marked rows are settled together or (on an error) none is.
        return db.useWriterConnection { c ->
            c.immediateTransaction {
                items.filter { acceptSuggestion(it.songId, it.filePath, it.startMs) }.mapTo(LinkedHashSet()) { it.songId }
            }
        }
    }

    private companion object {
        /** Song ids per bulk query, under SQLite's 999 bound variables (one more is the reason). */
        const val BULK_CHUNK = 900
    }

    override suspend fun dismissSuggestion(songId: Long, filePath: String) {
        val row = dao.get(songId) ?: return
        if (CueSource.fromStorage(row.source) != CueSource.Suggested) return
        dao.upsert(row.copy(filePath = filePath, source = CueSource.Dismissed.storage))
    }

    override suspend fun clearAll() = dao.clearAll()

    private fun List<SongCueEntity>.toUserMap(): Map<Long, CueRange> =
        filter { CueSource.fromStorage(it.source) == CueSource.User }.associate { it.songId to CueRange(it.startMs, it.endMs) }
}

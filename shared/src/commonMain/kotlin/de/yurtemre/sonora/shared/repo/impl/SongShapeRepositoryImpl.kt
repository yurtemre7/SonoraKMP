package de.yurtemre.sonora.shared.repo.impl

import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.library.PodcastRule
import de.yurtemre.sonora.shared.model.DropMarks
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongMoment
import de.yurtemre.sonora.shared.model.SongShape
import de.yurtemre.sonora.shared.repo.api.SongShapeRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class SongShapeRepositoryImpl(db: SonoraDatabase, private val podcasts: Flow<PodcastRule>) : SongShapeRepository {
    private val shapes = db.songShapeDao()
    private val marks = db.dropMarksDao()

    override fun shape(song: Song): Flow<SongShape?> =
        combine(shapes.observe(song.filePath), marks.observe(song.filePath), podcasts) { stored, marked, rule ->
            val row = stored?.takeIf { it.fileSig == R128Info.fileSig(song.fileSize, song.lastModifiedMs) }
            val own = marked?.let { DropMarks.decode(it.marks) } ?: DropMarks()
            when {
                rule.isPodcast(song) -> row?.let { SongShape(emptyList(), it.lengthMs, it.bands) }
                row != null -> SongShape(own.applyTo(SongMoment.decode(row.moments)), row.lengthMs, row.bands)
                own.drops.isNotEmpty() -> SongShape(own.applyTo(emptyList()), 0, null)
                else -> null
            }
        }

    override suspend fun setDrop(song: Song, positionMs: Long, isDrop: Boolean) =
        marks.change(song.filePath) { if (isDrop) it.withDrop(positionMs) else it.withoutDrop(positionMs) }

    override suspend fun clearMarks() = marks.clearAll()
}

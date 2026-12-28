package de.yurtemre.sonora.shared.repo.impl

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import de.yurtemre.sonora.shared.db.PodcastChoiceDao
import de.yurtemre.sonora.shared.db.PodcastChoiceEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.library.PodcastRule
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PodcastRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class PodcastRepositoryImpl(
    private val db: SonoraDatabase,
    private val settings: SettingsRepository,
    library: LibraryRepository,
) : PodcastRepository {
    private val dao = db.podcastChoiceDao()

    override val rule: Flow<PodcastRule> = podcastRule(dao, settings.podcastMinutes)

    private val unchecked: Flow<List<String>> =
        combine(library.podcasts, rule) { songs, rule -> songs.filter(rule::isUnchecked).map { it.filePath } }.distinctUntilChanged()

    override val toRemind: Flow<List<String>> =
        combine(unchecked, settings.podcastsPutOff) { paths, putOff -> paths.filterNot { it in putOff } }.distinctUntilChanged()

    override suspend fun choose(paths: Collection<String>, podcast: Boolean): Map<String, Boolean?> = tx {
        val now = dao.getAll().associate { it.filePath to it.isPodcast }
        dao.upsertAll(paths.map { PodcastChoiceEntity(it, podcast) })
        paths.associateWith { now[it] }
    }

    override suspend fun undo(before: Map<String, Boolean?>) = tx {
        dao.upsertAll(before.mapNotNull { (path, was) -> was?.let { PodcastChoiceEntity(path, it) } })
        before.filterValues { it == null }.keys.forEach { dao.delete(it) }
    }

    override suspend fun putOff() = settings.setPodcastsPutOff(unchecked.first().toSet())

    override suspend fun clearAll() = dao.clearAll()

    private suspend fun <T> tx(block: suspend () -> T): T = db.useWriterConnection { c -> c.immediateTransaction { block() } }
}

/** The rule as it is now, from the stored choices and the setting. */
internal fun podcastRule(dao: PodcastChoiceDao, minutes: Flow<Int>): Flow<PodcastRule> =
    combine(dao.observeAll().map { rows -> rows.associate { it.filePath to it.isPodcast } }, minutes, ::PodcastRule).distinctUntilChanged()

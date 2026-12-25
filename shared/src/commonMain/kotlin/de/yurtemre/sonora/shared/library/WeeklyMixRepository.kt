package de.yurtemre.sonora.shared.library

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.settings.SettingsKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.coroutines.CoroutineContext

/** The weekly mix as shown: [weekStartMs] of its week, [songs] resolved against the current library. */
data class WeeklyMixState(val weekStartMs: Long, val songs: List<Song>, val nextRefreshMs: Long)

/**
 * The UI must call [refreshIfNeeded] on resume, on the countdown tick, and whenever the library songs
 * become non-empty; [state] never generates a mix by itself.
 */
interface WeeklyMixRepository {
    /**
     * Current mix; re-emits when the library or the stored mix changes. Always reports the computed
     * current week start and next refresh; songs are empty while the stored mix belongs to another week.
     */
    fun state(zone: TimeZone): Flow<WeeklyMixState>

    /**
     * Generates and stores a new mix when none is stored for the current week; true when it did.
     * Returns false when the week is already stored and also when the library is empty (nothing is stored).
     */
    suspend fun refreshIfNeeded(zone: TimeZone): Boolean

    /**
     * Copies the current mix into a new playlist; the playlist is unaffected by later refreshes.
     * @throws StaleWeeklyMixException when the stored mix is not this week's ([state] shows it as empty then).
     */
    suspend fun saveAsPlaylist(name: String, zone: TimeZone): Playlist
}

/** The stored weekly mix belongs to another week than the current one: nothing is saved until it is refreshed. */
class StaleWeeklyMixException : IllegalStateException("The stored weekly mix is not this week's")

/**
 * Persisted value; paths (not ids) so the list survives a re-index. [weekDate] names the week ([WeeklyMix.weekDate]);
 * [weekStartMs] is another moment in every time zone and only tells the week of a mix stored before there was a date.
 */
@Serializable
data class StoredWeeklyMix(val weekStartMs: Long, val songPaths: List<String>, val weekDate: String? = null) {
    fun isOfWeek(nowMs: Long, zone: TimeZone): Boolean =
        if (weekDate != null) weekDate == WeeklyMix.weekDate(nowMs, zone) else weekStartMs == WeeklyMix.weekStart(nowMs, zone)
}

interface WeeklyMixStore {
    val stored: Flow<StoredWeeklyMix?>
    suspend fun save(mix: StoredWeeklyMix)
}

class DataStoreWeeklyMixStore(private val dataStore: DataStore<Preferences>) : WeeklyMixStore {
    override val stored: Flow<StoredWeeklyMix?> = dataStore.data.map { p ->
        p[SettingsKeys.WEEKLY_MIX]?.let { raw ->
            runCatching { json.decodeFromString<StoredWeeklyMix>(raw) }.getOrNull()
        }
    }

    override suspend fun save(mix: StoredWeeklyMix) {
        dataStore.edit { it[SettingsKeys.WEEKLY_MIX] = json.encodeToString(StoredWeeklyMix.serializer(), mix) }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

class WeeklyMixRepositoryImpl(
    private val library: LibraryRepository,
    private val stats: StatsRepository,
    private val playlists: PlaylistRepository,
    private val store: WeeklyMixStore,
    private val clock: Clock,
    /** Where the mix is built and looked up: a large library takes a moment. */
    private val worker: CoroutineContext = Dispatchers.Default,
) : WeeklyMixRepository {

    override fun state(zone: TimeZone): Flow<WeeklyMixState> =
        combine(library.songs, store.stored.distinctUntilChanged()) { songs, stored ->
            val now = clock.nowMs()
            val weekStart = WeeklyMix.weekStart(now, zone)
            WeeklyMixState(
                weekStartMs = weekStart,
                songs = resolve(stored?.takeIf { it.isOfWeek(now, zone) }, songs),
                nextRefreshMs = WeeklyMix.nextRefresh(now, zone),
            )
        }.flowOn(worker)

    private val refreshLock = Mutex()

    override suspend fun refreshIfNeeded(zone: TimeZone): Boolean = refreshLock.withLock {
        val now = clock.nowMs()
        val weekStart = WeeklyMix.weekStart(now, zone)
        if (store.stored.first()?.isOfWeek(now, zone) == true) return@withLock false
        val songs = library.songs.first()
        // An empty library usually means "not loaded yet"; do not lock in an empty week.
        if (songs.isEmpty()) return@withLock false
        val built = withContext(worker) { WeeklyMix.build(songs, stats.currentSnapshot().songs, now) }
        store.save(StoredWeeklyMix(weekStart, built.map { it.filePath }, WeeklyMix.weekDate(now, zone)))
        true
    }

    override suspend fun saveAsPlaylist(name: String, zone: TimeZone): Playlist {
        val stored = store.stored.first()?.takeIf { it.isOfWeek(clock.nowMs(), zone) } ?: throw StaleWeeklyMixException()
        val songs = library.songs.first().let { withContext(worker) { resolve(stored, it) } }
        return playlists.create(name, songs.map { it.id })
    }

    private fun resolve(stored: StoredWeeklyMix?, songs: List<Song>): List<Song> {
        if (stored == null) return emptyList()
        val byPath = songs.associateBy { it.filePath }
        return stored.songPaths.mapNotNull { byPath[it] }
    }
}

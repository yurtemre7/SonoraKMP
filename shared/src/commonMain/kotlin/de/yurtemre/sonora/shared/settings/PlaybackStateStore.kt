package de.yurtemre.sonora.shared.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Persisted last-played state (PLAY-24, audit/playback §11). Repeat mode is intentionally NOT persisted.
 * The small scalars (song, position, shuffle) stay in the settings DataStore; the queue lists live in
 * [queueFile] as JSON and are written only when they change. The queue keys older versions kept in the DataStore
 * (comma-separated ids, SPEC §5.3) are migrated once on first use, then removed.
 */
data class SavedPlaybackState(
    val songId: Long,
    val queueIds: List<Long>,
    val originalQueueIds: List<Long>,
    val positionMs: Long,
    val isShuffled: Boolean,
    /** Place of [songId] in [queueIds]; null when an older version saved it. */
    val currentIndex: Int? = null,
    val playlistContext: String? = null,
)

class PlaybackStateStore(
    private val dataStore: DataStore<Preferences>,
    private val queueFile: QueueBlobStore = InMemoryQueueBlobStore(),
) {
    @Serializable
    private data class QueueFile(
        val version: Int = 1,
        val queue: List<Long> = emptyList(),
        val original: List<Long> = emptyList(),
        val playlist: String? = null,
    )

    private val lock = Mutex()
    private var migrated = false

    /** What is on disk right now (null: unknown / not written), so unchanged saves cost nothing. */
    private var lastQueue: QueueFile? = null
    private var lastSaved: SavedPlaybackState? = null

    /** Returns null when no song id was saved. A missing or corrupt queue file yields empty queue lists. */
    suspend fun load(): SavedPlaybackState? = lock.withLock { loadLocked() }

    private suspend fun loadLocked(): SavedPlaybackState? {
        migrateLocked()
        val p = dataStore.data.first()
        val songId = p[SettingsKeys.LAST_PLAYED_SONG_ID] ?: return null
        val file = readQueueLocked()
        return SavedPlaybackState(
            songId = songId,
            queueIds = file.queue,
            originalQueueIds = file.original,
            positionMs = p[SettingsKeys.LAST_PLAYED_POSITION_MS] ?: 0L,
            isShuffled = p[SettingsKeys.LAST_PLAYED_IS_SHUFFLED] ?: false,
            currentIndex = p[SettingsKeys.LAST_PLAYED_INDEX],
            playlistContext = file.playlist,
        ).also { lastSaved = it }
    }

    /** The library gave songs other ids ([changes], old to new): the saved queue stays on the same songs (D-136). */
    suspend fun remapSongIds(changes: Map<Long, Long>) = lock.withLock {
        val state = loadLocked() ?: return@withLock
        fun List<Long>.remapped() = map { changes[it] ?: it }
        saveLocked(state.copy(
            songId = changes[state.songId] ?: state.songId,
            queueIds = state.queueIds.remapped(), originalQueueIds = state.originalQueueIds.remapped(),
        ))
    }

    suspend fun save(state: SavedPlaybackState) = lock.withLock { saveLocked(state) }

    private suspend fun saveLocked(state: SavedPlaybackState) {
        migrateLocked()
        if (state == lastSaved) return
        val queues = QueueFile(queue = state.queueIds, original = state.originalQueueIds, playlist = state.playlistContext)
        if (queues != lastQueue) lastQueue = if (tryWrite(queues)) queues else null
        val prev = lastSaved
        val scalarsChanged = prev == null || prev.songId != state.songId ||
            prev.positionMs != state.positionMs || prev.isShuffled != state.isShuffled || prev.currentIndex != state.currentIndex
        if (scalarsChanged) {
            dataStore.edit {
                it[SettingsKeys.LAST_PLAYED_SONG_ID] = state.songId
                it[SettingsKeys.LAST_PLAYED_POSITION_MS] = state.positionMs
                it[SettingsKeys.LAST_PLAYED_IS_SHUFFLED] = state.isShuffled
                state.currentIndex?.let { i -> it[SettingsKeys.LAST_PLAYED_INDEX] = i } ?: it.remove(SettingsKeys.LAST_PLAYED_INDEX)
            }
        }
        // A failed queue write leaves lastSaved unset so the next save retries it.
        lastSaved = if (lastQueue == queues) state else null
    }

    /** Position-only update for the periodic save (a tiny settings write; the queue file is untouched). */
    suspend fun savePosition(positionMs: Long) {
        lock.withLock {
            dataStore.edit { it[SettingsKeys.LAST_PLAYED_POSITION_MS] = positionMs }
            lastSaved = lastSaved?.copy(positionMs = positionMs)
        }
    }

    /** Clear on close player / notification dismiss (audit/playback §11). */
    suspend fun clear() {
        lock.withLock {
            try {
                queueFile.delete()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // an undeletable file is harmless: without a song id in the settings it is never restored
            }
            dataStore.edit {
                it.remove(SettingsKeys.LAST_PLAYED_SONG_ID)
                it.remove(SettingsKeys.LAST_PLAYED_QUEUE_IDS)
                it.remove(SettingsKeys.LAST_PLAYED_ORIGINAL_QUEUE_IDS)
                it.remove(SettingsKeys.LAST_PLAYED_POSITION_MS)
                it.remove(SettingsKeys.LAST_PLAYED_IS_SHUFFLED)
                it.remove(SettingsKeys.LAST_PLAYED_INDEX)
            }
            lastQueue = null
            lastSaved = null
        }
    }

    private suspend fun tryWrite(file: QueueFile): Boolean = try {
        queueFile.write(json.encodeToString(QueueFile.serializer(), file))
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private suspend fun tryRead(): QueueFile? = try {
        queueFile.read()?.let { json.decodeFromString(QueueFile.serializer(), it) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null // corrupt or unreadable: treated as no queue; the next save rewrites the file
    }

    private suspend fun readQueueLocked(): QueueFile {
        lastQueue = tryRead()
        return lastQueue ?: QueueFile()
    }

    /** One-time move of the queue keys out of the settings DataStore; the old keys go only once the file is safe. */
    private suspend fun migrateLocked() {
        if (migrated) return
        val p = dataStore.data.first()
        val oldQueue = p[SettingsKeys.LAST_PLAYED_QUEUE_IDS]
        val oldOriginal = p[SettingsKeys.LAST_PLAYED_ORIGINAL_QUEUE_IDS]
        if (oldQueue != null || oldOriginal != null) {
            val safe = tryRead() != null ||
                tryWrite(QueueFile(queue = parseIds(oldQueue), original = parseIds(oldOriginal)))
            if (!safe) return // retried on the next call; the old keys stay the source of truth
            dataStore.edit {
                it.remove(SettingsKeys.LAST_PLAYED_QUEUE_IDS)
                it.remove(SettingsKeys.LAST_PLAYED_ORIGINAL_QUEUE_IDS)
            }
        }
        migrated = true
    }

    internal companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parseIds(raw: String?): List<Long> =
            raw?.split(',')?.mapNotNull { it.trim().toLongOrNull() } ?: emptyList()
    }
}

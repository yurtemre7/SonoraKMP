package de.yurtemre.sonora.shared.repo.api

import de.yurtemre.sonora.shared.library.LibrarySearchIndex
import de.yurtemre.sonora.shared.library.TagEdit
import de.yurtemre.sonora.shared.library.searchIndexes
import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf

/** Song library cache in Room `songs` (SPEC §5.2, LIB-03..07). */
interface LibraryRepository {
    /**
     * The music library: every song with favorite fields joined (LIB-20), without hidden songs and [podcasts]. Hot and
     * shared: one upstream for all collectors, replays the latest list.
     */
    val songs: Flow<List<Song>>
    /** The files that count as podcasts (LIB-34, `PodcastRule`), in the order of [allSongs]. */
    val podcasts: Flow<List<Song>> get() = flowOf(emptyList())
    /**
     * [songs] and [podcasts] together: for what the user may have put a podcast into (queue, playlists, favorites), what
     * was played, and everything about files (folders, device sync).
     */
    val allSongs: Flow<List<Song>> get() = songs
    /**
     * LIB-13: the search index over [songs], rebuilt per emission off the main thread, reusing the folds of songs
     * whose searchable fields did not change.
     *
     * The default builds a separate, cold index per collector and is meant for test fakes only: a real
     * implementation must override it with one shared hot flow (as `LibraryRepositoryImpl` does with `shareHot`),
     * or every collector folds the whole library again.
     */
    val searchIndex: Flow<LibrarySearchIndex> get() = songs.searchIndexes()
    /** LIB-07: artist nameLower → image path. */
    val artistImages: Flow<Map<String, String>>
    val isSyncing: Flow<Boolean>
    /** Progress of the background enrichment after a sync (artwork, lyrics, …); null when idle. */
    val backgroundWork: StateFlow<BackgroundWork?>
    /** Every stage running right now (several run in parallel), lowest stage first; empty when idle. */
    val backgroundTasks: StateFlow<List<BackgroundWork>> get() = MutableStateFlow(emptyList())

    /**
     * Old to new song ids, each time a scan gave songs other ids (D-136): a loaded queue replaces its ids with these.
     * An id can be both old and new, so a list is translated in one step.
     */
    val renumbered: Flow<Map<Long, Long>> get() = emptyFlow()

    suspend fun getSong(id: Long): Song?
    suspend fun getSongByPath(filePath: String): Song?

    /**
     * LIB-04 incremental sync via [LibraryScanner]; when MediaStore ids change, performs the D-49 relink
     * (playlists, stats, favorites by file path) in the same transaction. Errors keep the cache (D-19).
     */
    suspend fun sync(): SyncOutcome

    /**
     * LIB-30: a [sync] in the background, only when the system's media index changed since the last one; null when there
     * was nothing to do. It never shows as [isSyncing], and unlike [sync] it only drops a song whose file is really
     * gone, so an SD card that is out or an index being rebuilt can't empty the library unasked.
     */
    suspend fun syncIfChanged(): SyncOutcome? = null

    /**
     * [songs] of a large library follows quick successions of changes only every few seconds (LIB-33). Call this after
     * a change made elsewhere that has to show at once.
     */
    fun showChangesNow() {}

    /** LIB-05: patch art paths of rows after background extraction (D-20). */
    suspend fun updateArtwork(artworkBySongId: Map<Long, String?>)
    suspend fun updateSeedColor(songId: Long, seedColor: Int?)
    /** PLAY-09 ReplayGain scan results. */
    suspend fun updateReplayGain(songs: List<Song>)
    /** Writes an already-saved tag edit to the song's row so the library shows it without a rescan. */
    suspend fun updateTags(songId: Long, edit: TagEdit)
    suspend fun clearAll()
}

sealed interface SyncOutcome {
    /**
     * [idRemap] old → new song ids applied by the D-49 relink. A song that is gone while another song got its id maps to
     * an id that no song has.
     */
    data class Success(val songCount: Int, val durationMs: Long, val idRemap: Map<Long, Long>) : SyncOutcome
    data object FolderMissing : SyncOutcome
    /** SonoraKMP may not read the music. */
    data object NoAccess : SyncOutcome
    data class Failed(val error: Throwable) : SyncOutcome
}

/**
 * One running stage with item progress ([done] of [total]); `total == 0` means the amount is unknown
 * (indeterminate), e.g. while the folder is being listed.
 */
data class BackgroundWork(val stage: Stage, val done: Int, val total: Int) {
    val isIndeterminate: Boolean get() = total <= 0

    /** Declaration order is the display priority: the first running stage is the headline. */
    enum class Stage { Scanning, Indexing, Artwork, Lyrics, ArtistImages, ReplayGain, Durations, Tags, Colors }
}

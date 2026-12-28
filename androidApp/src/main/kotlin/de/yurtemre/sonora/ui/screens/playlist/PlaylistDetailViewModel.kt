package de.yurtemre.sonora.ui.screens.playlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.playlist.PlaylistEdits
import de.yurtemre.sonora.shared.repo.api.FavoritesRepository
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.repo.api.RemovedPlaylistEntry
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One playlist row. [key] names the row, not the song: a song that appears twice (queue-saved playlists) has two keys,
 * and the key of a removed row is never used again.
 */
data class PlaylistEntry(val key: Long, val song: Song)

sealed interface PlaylistDetailState {
    data object Loading : PlaylistDetailState
    data object NotFound : PlaylistDetailState
    data class Loaded(
        val playlist: Playlist,
        val entries: List<PlaylistEntry>,
        val totalMs: Long,
        val favoriteIds: Set<Long>,
    ) : PlaylistDetailState
}

class PlaylistDetailViewModel(
    private val id: String,
    private val playlists: PlaylistRepository,
    library: LibraryRepository,
    private val favorites: FavoritesRepository,
) : ViewModel() {

    /** The rows as last shown or edited, so that a row keeps its key when the repository emits. */
    private val rows = MutableStateFlow(emptyList<PlaylistEntry>())

    /** Not from 0: keys saved before process death must not match other rows afterwards. */
    private val nextKey = AtomicLong(System.currentTimeMillis() shl 20)

    private val writes = Mutex()

    val state: StateFlow<PlaylistDetailState> = combine(
        playlists.playlist(id), library.allSongs, favorites.favoriteSongs,
    ) { p, songs, favs ->
        if (p == null) return@combine PlaylistDetailState.NotFound
        val byId = songs.associateBy { it.id }
        val visible = p.songIds.mapNotNull { byId[it] }
        val entries = rows.updateAndGet { old ->
            val keys = PlaylistEdits.copies(old.map { it.song.id }).zip(old.map { it.key }).toMap()
            PlaylistEdits.copies(visible.map { it.id }).zip(visible) { copy, song ->
                PlaylistEntry(keys[copy] ?: nextKey.getAndIncrement(), song)
            }
        }
        PlaylistDetailState.Loaded(p, entries, entries.sumOf { it.song.durationMs }, favs.keys)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaylistDetailState.Loading)

    /** Fire-and-forget writes survive leaving the screen (e.g. delete then pop) and run in the order they were asked for. */
    private fun write(block: suspend PlaylistRepository.() -> Unit) {
        viewModelScope.launch(NonCancellable) { writes.withLock { playlists.block() } }
    }

    fun rename(name: String) = write { rename(id, name) }
    fun setDescription(d: String?) = write { setDescription(id, d) }
    fun setCover(bytes: ByteArray?) = write { setCover(id, bytes) }
    fun delete() = write { delete(id) }

    /** Stores the order of the rows on screen; songs that are not shown keep their place. */
    fun reorder(order: List<PlaylistEntry>) {
        rows.value = order
        write { reorder(id, order.map { it.song.id }) }
    }

    fun addSongs(ids: List<Long>) = write { addSongs(id, ids) }

    /** Removes the rows with [keys] of the rows on screen ([shown]), not other copies of their songs. */
    fun remove(shown: List<PlaylistEntry>, keys: Set<Long>): Deferred<List<RemovedPlaylistEntry>> {
        rows.value = shown.filterNot { it.key in keys }
        val copies = PlaylistEdits.copies(shown.map { it.song.id }).filterIndexed { i, _ -> shown[i].key in keys }
        val removal = CompletableDeferred<List<RemovedPlaylistEntry>>()
        write { removal.complete(removeEntries(id, copies)) }
        return removal
    }

    /** Undo for [remove]. */
    fun restore(removal: Deferred<List<RemovedPlaylistEntry>>) = write { restoreEntries(id, removal.await()) }

    fun setFavorite(songs: List<Song>, favorite: Boolean) {
        viewModelScope.launch(NonCancellable) {
            favorites.setSongsFavorite(songs.associate { it.id to it.filePath }, favorite)
        }
    }

    suspend fun exportM3u(relativeTo: String? = null): String? =
        withContext(Dispatchers.IO) { runCatching { playlists.exportM3u(id, relativeTo) }.getOrNull() }
}

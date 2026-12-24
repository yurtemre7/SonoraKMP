package de.yurtemre.sonora.shared.repo.api

import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.playlist.PlaylistCopy
import de.yurtemre.sonora.shared.playlist.PlaylistEdits
import kotlinx.coroutines.flow.Flow

/** An entry taken out by [PlaylistRepository.removeEntries], with the [position] it had. */
data class RemovedPlaylistEntry(val position: Int, val songId: Long, val filePath: String?)

/** Playlists (LIB-16..19). Song ids not in the library are kept in storage (LIB-16). */
/** Result of an M3U import: [found] of the file's [total] songs are in the library; no [playlist] when none is. */
data class M3uImport(val playlist: Playlist?, val found: Int, val total: Int)

interface PlaylistRepository {
    val playlists: Flow<List<Playlist>>
    fun playlist(id: String): Flow<Playlist?>

    /** LIB-16: id = epoch-ms string, bumped while colliding (D-24). */
    suspend fun create(name: String, songIds: List<Long> = emptyList(), description: String? = null): Playlist
    suspend fun delete(id: String)
    suspend fun rename(id: String, name: String)
    /** null clears. */
    suspend fun setDescription(id: String, description: String?)
    /** LIB-17: stores processed JPEG bytes, deletes the old file; null removes the cover. */
    suspend fun setCover(id: String, jpegBytes: ByteArray?)
    /** LIB-16: dedupes, appends. */
    suspend fun addSongs(id: String, songIds: List<Long>)
    /** LIB-16: removes all occurrences ("this song is not in the playlist"); [removeEntries] removes single entries. */
    suspend fun removeSongs(id: String, songIds: List<Long>)
    /** LIB-16: removes exactly the named [copies]; the result undoes it through [restoreEntries]. */
    suspend fun removeEntries(id: String, copies: Collection<PlaylistCopy>): List<RemovedPlaylistEntry>
    /** Puts [removed] back where they were, keeping whatever else changed since. No-op when the playlist is gone. */
    suspend fun restoreEntries(id: String, removed: List<RemovedPlaylistEntry>)
    /**
     * LIB-16: puts the entries named by [songIds] in that order. Never adds or drops an entry: the ones [songIds] leaves
     * out (hidden or missing songs the screen cannot show) keep their place ([PlaylistEdits.reorder]).
     */
    suspend fun reorder(id: String, songIds: List<Long>)
    /** LIB-16 save queue as playlist — no dedupe. */
    suspend fun createFromQueue(name: String, songIds: List<Long>): Playlist
    /**
     * LIB-18: returns the absolute path of `cacheDir/share/<name>.m3u`. With [relativeTo] (the music root, where the
     * shared file is expected to be saved) song paths under it are written relative to it, others stay absolute.
     */
    suspend fun exportM3u(id: String, relativeTo: String? = null): String
    /** LIB-19: null when nothing matched. */
    suspend fun importM3u(uri: String, fileName: String, description: String): M3uImport?
    /** D-49: rewrite entries whose song id changed on re-index (old → new, matched by file path). */
    suspend fun relinkSongIds(idRemap: Map<Long, Long>)
    /** BAK-04 merge (backup wins by id). */
    suspend fun upsertAll(playlists: List<Playlist>)
    suspend fun clearAll()
}

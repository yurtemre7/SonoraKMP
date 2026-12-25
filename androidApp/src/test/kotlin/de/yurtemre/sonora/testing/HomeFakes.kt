package de.yurtemre.sonora.testing

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.playlist.PlaylistCopy
import de.yurtemre.sonora.shared.repo.api.FavoritesRepository
import de.yurtemre.sonora.shared.repo.api.PlayEventRecord
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.repo.api.RemovedPlaylistEntry
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import de.yurtemre.sonora.shared.stats.PlayEndReason
import de.yurtemre.sonora.shared.stats.PlayTrace
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf

/** Stats with a settable [state]; its `subscriptionCount` tells whether anyone collects [snapshot]. */
class FakeStats(initial: StatsSnapshot = StatsSnapshot()) : StatsRepository {
    val state = MutableStateFlow(initial)
    override val snapshot: Flow<StatsSnapshot> = state
    override suspend fun currentSnapshot(): StatsSnapshot = state.value
    override suspend fun recordRecent(songId: Long, atMs: Long) {}
    override suspend fun recordCompleteListen(songId: Long, atMs: Long, weekday: Int, localDate: String, playlistId: String?, hour: Int) {}
    override suspend fun recordSkip(songId: Long) {}
    override suspend fun recordRestart(songId: Long) {}
    override suspend fun recordShuffleSession() {}
    override suspend fun recordPlayEvent(songId: Long, startedAtMs: Long, endedAtMs: Long, playedMs: Long, endPositionMs: Long, reason: PlayEndReason) {}
    override suspend fun prunePlayEvents(cutoffMs: Long): Int = 0
    override fun observePlayEventStarts(limit: Int): Flow<List<Long>> = flowOf(emptyList())
    override suspend fun playEventsBetween(fromMs: Long, toMs: Long, limit: Int): List<PlayEventRecord> = emptyList()
    override fun observePlayTraces(): Flow<List<PlayTrace>> = flowOf(emptyList())
    override fun observeAlbumPlaythroughs(songIds: List<Long>): Flow<Int> = flowOf(0)
    override suspend fun earliestPlayEventMs(): Long? = null
    override suspend fun playEventsAfter(afterId: Long, limit: Int): List<PlayEventRecord> = emptyList()
    override suspend fun deletePlayEventsBetween(fromMs: Long, toMs: Long): Int = 0
    override fun pauseRecording() {}
    override fun resumeRecording() {}
    override suspend fun reset() {}
    override suspend fun replaceAll(snapshot: StatsSnapshot) {}
    override suspend fun mergeDelta(delta: StatsSnapshot) {}
    override suspend fun relinkSongIds(idRemap: Map<Long, Long>) {}
}

/** Playlists held in a settable [state]. */
class FakePlaylists(initial: List<Playlist> = emptyList()) : PlaylistRepository {
    val state = MutableStateFlow(initial)
    override val playlists: Flow<List<Playlist>> = state
    override fun playlist(id: String): Flow<Playlist?> = flowOf(state.value.firstOrNull { it.id == id })
    override suspend fun create(name: String, songIds: List<Long>, description: String?): Playlist = error("unused")
    override suspend fun delete(id: String) {}
    override suspend fun rename(id: String, name: String) {}
    override suspend fun setDescription(id: String, description: String?) {}
    override suspend fun setCover(id: String, jpegBytes: ByteArray?) {}
    override suspend fun addSongs(id: String, songIds: List<Long>) {}
    override suspend fun removeSongs(id: String, songIds: List<Long>) {}
    override suspend fun removeEntries(id: String, copies: Collection<PlaylistCopy>): List<RemovedPlaylistEntry> = emptyList()
    override suspend fun restoreEntries(id: String, removed: List<RemovedPlaylistEntry>) {}
    override suspend fun reorder(id: String, songIds: List<Long>) {}
    override suspend fun createFromQueue(name: String, songIds: List<Long>): Playlist = error("unused")
    override suspend fun exportM3u(id: String, relativeTo: String?): String = ""
    override suspend fun importM3u(uri: String, fileName: String, description: String): de.yurtemre.sonora.shared.repo.api.M3uImport? = null
    override suspend fun relinkSongIds(idRemap: Map<Long, Long>) {}
    override suspend fun upsertAll(playlists: List<Playlist>) {}
    override suspend fun clearAll() {}
}

/** Favourite songs (id → favourited at) in a settable flow; albums and artists stay empty. */
class FakeFavorites(initial: Map<Long, Long> = emptyMap()) : FavoritesRepository {
    override val favoriteSongs = MutableStateFlow(initial)
    override val favoriteAlbums: Flow<Map<String, Long>> = flowOf(emptyMap())
    override val favoriteArtists: Flow<Map<String, Long>> = flowOf(emptyMap())
    override suspend fun toggleSong(songId: Long, filePath: String) {}
    override suspend fun setSongsFavorite(songs: Map<Long, String>, favorite: Boolean) {}
    override suspend fun toggleAlbum(key: String) {}
    override suspend fun toggleArtist(key: String) {}
    override suspend fun mergeAll(songs: Map<Long, Pair<String, Long>>, albums: Map<String, Long>, artists: Map<String, Long>) {}
    override suspend fun relinkByPath(currentIdsByPath: Map<String, Long>) {}
    override suspend fun clearAll() {}
}

/** Preferences in memory: reads and writes complete on the caller's dispatcher, so virtual time sees them at once. */
class MemoryDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> = state
    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        transform(state.value).also { state.value = it }
}

/** A play request seen by [RecordingPlayback]. */
data class PlayCall(val shuffled: Boolean, val songs: List<Song>, val first: Song? = null)

/** [FakePlayback] that records what it is asked to play. */
class RecordingPlayback(private val base: FakePlayback = FakePlayback()) : PlaybackConnection by base {
    val calls = mutableListOf<PlayCall>()
    /** Where the songs of [playSongFrom] were asked to start. */
    val positions = mutableListOf<Long>()
    override fun playSongFrom(song: Song, list: List<Song>, positionMs: Long) { calls += PlayCall(false, list, song); positions += positionMs }
    override fun playSong(song: Song, list: List<Song>, playlistId: String?) { calls += PlayCall(false, list, song) }
    override fun playShuffled(list: List<Song>, playlistId: String?) { calls += PlayCall(true, list) }
}

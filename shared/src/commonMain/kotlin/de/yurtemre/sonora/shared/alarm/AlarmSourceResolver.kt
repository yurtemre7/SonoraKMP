package de.yurtemre.sonora.shared.alarm

import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song

/** What an alarm source plays right now: the songs in play order, and the playlist id to show as context (if any). */
data class ResolvedAlarmSource(val songs: List<Song>, val playlistId: String? = null)

/** Turns an [AlarmSource] into songs of the current library; null means "play the system alarm sound instead". */
object AlarmSourceResolver {
    fun resolve(source: AlarmSource, library: List<Song>, playlists: List<Playlist>): ResolvedAlarmSource? {
        val resolved = when (source) {
            AlarmSource.DefaultSound -> null
            is AlarmSource.Song -> library.firstOrNull { it.id == source.id }?.let { ResolvedAlarmSource(listOf(it)) }
            is AlarmSource.Playlist -> playlists.firstOrNull { it.id == source.id }?.let { playlist ->
                val byId = library.associateBy { it.id }
                // Ids the library no longer has are skipped (a playlist keeps them, LIB-16).
                ResolvedAlarmSource(playlist.songIds.mapNotNull { byId[it] }, playlist.id)
            }
            // The same lookup as the album screen, so the alarm plays what that screen shows.
            is AlarmSource.Album -> ResolvedAlarmSource(AlbumGrouper.find(source.name, source.artist, library).songs)
        }
        return resolved?.takeIf { it.songs.isNotEmpty() }
    }
}

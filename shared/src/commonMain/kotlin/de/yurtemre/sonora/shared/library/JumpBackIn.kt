package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot

data class JumpBackItem(val albumName: String, val albumArtist: String, val coverSong: Song, val songs: List<Song>)

object JumpBackIn {
    /** The songs of one [JumpBackItem] in track order, looked up again by its names; empty when the album is gone. */
    fun albumSongs(songs: List<Song>, albumName: String, albumArtist: String): List<Song> {
        val key = albumName.trim().lowercase() to albumArtist.lowercase()
        return AlbumGrouper.sortTracks(songs.distinctBy { it.id }.filter { keyOf(it) == key })
    }

    /** Null for a song without an album. */
    private fun keyOf(s: Song): Pair<String, String>? =
        s.album.trim().takeIf { it.isNotEmpty() }?.let { it.lowercase() to AlbumGrouper.albumArtistOf(s).lowercase() }

    /** Most recently played distinct albums, newest first; blank album names are skipped. */
    fun recentAlbums(songs: List<Song>, stats: StatsSnapshot, limit: Int = 3): List<JumpBackItem> {
        if (limit <= 0) return emptyList()
        val buckets = LinkedHashMap<Pair<String, String>, MutableList<Song>>()
        for (s in songs.distinctBy { it.id }) {
            buckets.getOrPut(keyOf(s) ?: continue) { ArrayList() }.add(s)
        }
        return buckets.values
            .mapNotNull { group ->
                val last = group.mapNotNull { stats.songs[it.id]?.lastPlayedAtMs }.maxOrNull() ?: return@mapNotNull null
                last to group
            }
            .sortedByDescending { it.first }
            .take(limit)
            .map { (_, group) ->
                val sorted = AlbumGrouper.sortTracks(group)
                val first = sorted.first()
                JumpBackItem(first.album.trim(), AlbumGrouper.albumArtistOf(first), first, sorted)
            }
    }
}

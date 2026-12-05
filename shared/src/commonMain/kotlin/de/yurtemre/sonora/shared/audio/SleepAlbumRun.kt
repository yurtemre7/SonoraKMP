package de.yurtemre.sonora.shared.audio

import de.yurtemre.sonora.shared.model.Song

/**
 * "Stop at the end of the album": how many songs of the current album are left in the queue, the current one
 * included. Counts the contiguous run of songs of the same album starting at the current entry; when the queue
 * leaves the album (or the album simply ends) the run ends there. The result feeds the track-count sleep timer.
 */
object SleepAlbumRun {
    /** Songs left in the current album run, or 0 when there is no current song or it has no album. */
    fun songsLeft(queue: List<Song>, currentIndex: Int): Int {
        val current = queue.getOrNull(currentIndex) ?: return 0
        val key = albumKey(current) ?: return 0
        var end = currentIndex
        while (end + 1 < queue.size && albumKey(queue[end + 1]) == key) end++
        return end - currentIndex + 1
    }

    /** Identity of an album: the library album id when known, else album title + album artist (case-insensitive). */
    internal fun albumKey(song: Song): String? {
        song.albumId?.let { return "id:$it" }
        val title = song.album.trim()
        if (title.isEmpty()) return null
        val artist = (song.albumArtist ?: song.artist).trim()
        return "t:${title.lowercase()}\u0000${artist.lowercase()}"
    }
}

package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.ArtistGroup
import de.yurtemre.sonora.shared.model.Song

/** Artist grouping (LIB-11, audit/data §5.3). */
object ArtistGrouper {
    fun build(songs: List<Song>, albums: List<AlbumGroup>, localImages: Map<String, String>? = null): List<ArtistGroup> {
        val names = LinkedHashMap<String, String>()
        val songsByArtist = HashMap<String, MutableList<Song>>()
        for (song in songs) {
            for (artist in ArtistParser.parse(song.artist)) {
                val lower = artist.lowercase()
                names.getOrPut(lower) { artist }
                songsByArtist.getOrPut(lower) { ArrayList() }.add(song)
            }
        }
        // One pass over the albums, not one per artist: that grew with the square of the library.
        val albumsByArtist = HashMap<String, MutableList<AlbumGroup>>()
        for (album in albums) {
            for (lower in artistsOf(album)) albumsByArtist.getOrPut(lower) { ArrayList() }.add(album)
        }
        return names.map { (lower, display) ->
            ArtistGroup(
                name = display,
                songs = songsByArtist.getValue(lower),
                albums = albumsByArtist[lower].orEmpty(),
                localImagePath = localImages?.get(lower),
            )
        }.sortedBy { it.name.lowercase() }
    }

    /** Lower-case names of everyone on [album]: its own artist and those of its songs. */
    private fun artistsOf(album: AlbumGroup): Set<String> {
        val names = HashSet<String>()
        album.songs.forEach { s -> ArtistParser.parse(s.artist).forEach { names += it.lowercase() } }
        names += album.artist.lowercase()
        return names
    }

    /** `buildArtistGroup(name, songs)` lookup; groups only this artist. */
    fun find(name: String, songs: List<Song>, localImages: Map<String, String>? = null): ArtistGroup {
        val lower = name.trim().lowercase()
        var display: String? = null
        val own = songs.filter { song ->
            val match = ArtistParser.parse(song.artist).firstOrNull { it.lowercase() == lower } ?: return@filter false
            if (display == null) display = match
            true
        }
        return ArtistGroup(
            name = display ?: return ArtistGroup(name, emptyList(), emptyList(), null),
            songs = own,
            albums = AlbumGrouper.build(songs).filter { lower in artistsOf(it) },
            localImagePath = localImages?.get(lower),
        )
    }
}

package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.AlbumSort
import de.yurtemre.sonora.shared.model.ArtistGroup
import de.yurtemre.sonora.shared.model.ArtistSort
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongSort

/**
 * Library search (LIB-13, audit/data §6). AND of whitespace terms; each term matches as a substring of a field,
 * ignoring case, accents, kana type and punctuation ("acdc" finds "AC/DC"). Songs search title, artist, album,
 * album artist and genre (genre only as a whole word), and a four-digit term also matches the year. With a query,
 * results are ranked by relevance (whole field > field start > word start > inside a word, title > artist > album),
 * a field that equals or starts with the whole query ranks first, and the chosen sort only orders equally relevant
 * results. Not thread-safe. The matching and scoring live in [SearchMatcher]/[SearchTarget], which the pickers use too.
 */
class LibrarySearchIndex(songs: List<Song> = emptyList()) {
    private var songs: List<Song> = songs
    private val sortedCache = HashMap<String, List<Song>>()
    private val folded = HashMap<Long, SearchTarget>()

    fun build(songs: List<Song>) {
        this.songs = songs
        sortedCache.clear()
        folded.clear()
    }

    fun getSortedSongs(sort: SongSort, ascending: Boolean): List<Song> =
        sortedCache.getOrPut("${sort.storageName}_$ascending") { LibrarySorter.sortSongs(songs, sort, ascending) }

    /**
     * [order] replaces the plain sort for ordering the matches before the (stable) relevance ranking, for sorts that
     * need outside data such as play counts; it only decides between equally relevant songs.
     */
    fun searchSongs(
        query: String,
        sort: SongSort = SongSort.Title,
        ascending: Boolean = true,
        order: ((List<Song>) -> List<Song>)? = null,
    ): List<Song> {
        val q = SearchQuery.parse(query) ?: return getSortedSongs(sort, ascending)
        val scored = HashMap<Long, Int>()
        val matches = songs.filter { s ->
            val score = folded.getOrPut(s.id) { SearchTarget.song(s) }.score(q)
            if (score > 0) scored[s.id] = score
            score > 0
        }
        return (order?.invoke(matches) ?: LibrarySorter.sortSongs(matches, sort, ascending)).sortedByDescending { scored[it.id] ?: 0 }
    }

    fun searchAlbums(albums: List<AlbumGroup>, query: String, sort: AlbumSort = AlbumSort.Name, ascending: Boolean = true): List<AlbumGroup> {
        val q = SearchQuery.parse(query) ?: return LibrarySorter.sortAlbums(albums, sort, ascending)
        // Matches keep the input order (not a hash map's key order), so equal results never shuffle between calls.
        val scores = HashMap<AlbumGroup, Int>()
        val matches = albums.filter { a ->
            val sc = SearchTarget.album(a).score(q)
            if (sc > 0) scores[a] = sc
            sc > 0
        }
        return LibrarySorter.sortAlbums(matches, sort, ascending).sortedByDescending { scores[it] ?: 0 }
    }

    fun searchArtists(artists: List<ArtistGroup>, query: String, sort: ArtistSort = ArtistSort.Name, ascending: Boolean = true): List<ArtistGroup> {
        val q = SearchQuery.parse(query) ?: return LibrarySorter.sortArtists(artists, sort, ascending)
        val scores = HashMap<ArtistGroup, Int>()
        val matches = artists.filter { a ->
            val sc = SearchTarget.artist(a).score(q)
            if (sc > 0) scores[a] = sc
            sc > 0
        }
        return LibrarySorter.sortArtists(matches, sort, ascending).sortedByDescending { scores[it] ?: 0 }
    }

    companion object {
        /**
         * Playlists whose name matches every term of [query] (the same matcher as songs: "acdc" finds "AC/DC Hits",
         * "90s rock" finds "Rock 90s"), most relevant first; equally relevant ones keep the order of [playlists], so
         * sort first and filter second. All of them, in order, for a blank query.
         */
        fun filterPlaylists(playlists: List<Playlist>, query: String): List<Playlist> =
            SearchMatcher.playlists(playlists).search(query)
    }
}

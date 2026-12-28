package de.yurtemre.sonora.ui.screens.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.library.ArtistGrouper
import de.yurtemre.sonora.shared.library.SplitRules
import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.ArtistGroup
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.repo.api.SongStats
import de.yurtemre.sonora.shared.stats.AlbumPlaythroughs
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.stats.Ranked
import de.yurtemre.sonora.shared.stats.StatsAggregates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class StatsUi(
    val loaded: Boolean = false,
    val completeListens: Int = 0,
    val uniqueSongs: Int = 0,
    val albumsHeard: Int = 0,
    /** Albums heard start to finish at least once (every track Completed within one session, from play_events). */
    val albumsFinished: Int = 0,
    val artistsHeard: Int = 0,
    val playlistsPlayed: Int = 0,
    val shuffleSessions: Int = 0,
    val skips: Int = 0,
    val restarts: Int = 0,
    /** Sun=0..Sat=6. */
    val mostActiveDay: Int? = null,
    val firstSong: Song? = null,
    /** yyyy-MM-dd. */
    val firstDate: String? = null,
    val topSongs: List<Ranked<Song>> = emptyList(),
    val songDetail: Map<Long, SongStats> = emptyMap(),
    val topAlbums: List<Ranked<AlbumGroup>> = emptyList(),
    val topArtists: List<Ranked<ArtistGroup>> = emptyList(),
    val topPlaylists: List<Ranked<Playlist>> = emptyList(),
    /** Playlist id → songs that still exist (FIX D-18). */
    val playlistSongCounts: Map<String, Int> = emptyMap(),
    val playlistCovers: Map<String, String?> = emptyMap(),
) {
    val isEmpty: Boolean get() = loaded && completeListens == 0 && uniqueSongs == 0 && skips == 0 && firstSong == null
}

/** STAT-05/06 view model; all aggregation runs off the main thread. */
class StatsViewModel(
    library: LibraryRepository,
    playlists: PlaylistRepository,
    private val stats: StatsRepository,
) : ViewModel() {
    /** The library in groups: the costly part, so it follows the library only and not every play. */
    private class Groups(val songs: List<Song>, all: List<Song>, val albums: List<AlbumGroup>, val artists: List<ArtistGroup>) {
        /** Podcasts too, which a playlist may hold. */
        val byId: Map<Long, Song> = all.associateBy { it.id }
        val albumOf: Map<Long, String> = buildMap { albums.forEach { a -> a.key().let { key -> a.songs.forEach { put(it.id, key) } } } }
    }

    private data class Heard(val groups: Groups, val albumsFinished: Int)

    private val groups: Flow<Groups> = combine(library.songs, library.allSongs, library.artistImages, SplitRules.artist) { songs, all, images, _ ->
        val albums = AlbumGrouper.build(songs)
        Groups(songs, all, albums, ArtistGrouper.build(songs, albums, images))
    }

    /** `play_events` is written several times per song, but rarely finishes an album: only that goes on from here. */
    private val heard: Flow<Heard> = combine(groups, stats.observePlayTraces()) { g, traces ->
        Heard(g, AlbumPlaythroughs.albumsHeard(AlbumPlaythroughs.count(traces, g.albumOf)))
    }.distinctUntilChanged()

    val ui: StateFlow<StatsUi> = combine(heard, playlists.playlists, stats.snapshot) { (g, albumsFinished), lists, s ->
        val topSongs = StatsAggregates.topSongs(s, g.songs)
        val topPlaylists = StatsAggregates.topPlaylists(s, lists)
        StatsUi(
            loaded = true,
            completeListens = s.completeListens,
            uniqueSongs = StatsAggregates.uniqueSongsPlayed(s),
            albumsHeard = StatsAggregates.albumListenCount(s, g.albums),
            albumsFinished = albumsFinished,
            artistsHeard = StatsAggregates.artistListenCount(s, g.artists),
            playlistsPlayed = StatsAggregates.playlistsWithPlays(s),
            shuffleSessions = s.shuffleSessions,
            skips = StatsAggregates.totalSkips(s),
            restarts = StatsAggregates.totalRestarts(s),
            mostActiveDay = StatsAggregates.mostActiveDay(s),
            firstSong = StatsAggregates.firstPlayedSong(s, g.songs),
            firstDate = s.firstPlayedDate,
            topSongs = topSongs,
            songDetail = topSongs.associate { it.item.id to (s.songs[it.item.id] ?: SongStats()) },
            topAlbums = StatsAggregates.topAlbums(s, g.albums),
            topArtists = StatsAggregates.topArtists(s, g.artists),
            topPlaylists = topPlaylists,
            playlistSongCounts = topPlaylists.associate { r -> r.item.id to r.item.songIds.count { it in g.byId } },
            playlistCovers = topPlaylists.associate { r ->
                r.item.id to (r.item.coverPath ?: r.item.songIds.firstNotNullOfOrNull { g.byId[it]?.artworkPath })
            },
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsUi())

    fun reset() { viewModelScope.launch { stats.reset() } }
}

package de.yurtemre.sonora.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.library.ArtistGrouper
import de.yurtemre.sonora.shared.library.SplitRules
import de.yurtemre.sonora.shared.library.LibrarySearchIndex
import de.yurtemre.sonora.shared.library.LibrarySorter
import de.yurtemre.sonora.shared.library.SearchTargetCache
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import de.yurtemre.sonora.ui.screens.home.dashboard.SEARCH_DEBOUNCE_MS
import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.AlbumSort
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.ArtistGroup
import de.yurtemre.sonora.shared.model.ArtistSort
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.PlaylistSort
import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongActivityView
import de.yurtemre.sonora.shared.model.SongSort
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.repo.api.SyncOutcome
import de.yurtemre.sonora.shared.repo.impl.LibraryRepositoryImpl
import de.yurtemre.sonora.shared.stats.StatsAggregates
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.ui.navigation.LibraryTab
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Current sort of one tab; [key] is the sort enum's storage name. */
data class TabSort(val key: String, val ascending: Boolean)

/**
 * Sorted + filtered content of one Home tab. Only the list matching [tab] is filled.
 * [totalCount] is the unfiltered size (for "no results" vs. "empty library").
 */
data class HomeTabState(
    val tab: LibraryTab,
    val query: String = "",
    val sort: TabSort = TabSort("", true),
    val songs: List<Song> = emptyList(),
    val albums: List<AlbumGroup> = emptyList(),
    val artists: List<ArtistGroup> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val totalCount: Int = 0,
    val loaded: Boolean = false,
    /** Library song ids, so playlist counts can hide missing songs (LIB-16). */
    val librarySongIds: Set<Long> = emptySet(),
    /** Play counts per song id, filled only for the "plays" sort (row subtitle). */
    val playCounts: Map<Long, Int> = emptyMap(),
) {
    val count: Int get() = when (tab) {
        LibraryTab.Songs -> songs.size
        LibraryTab.Albums -> albums.size
        LibraryTab.Artists -> artists.size
        LibraryTab.Playlists -> playlists.size
    }
    val totalDurationMs: Long get() = songs.sumOf { it.durationMs }
}

/**
 * The songs of [groups] in order, as one list without copying them: the album and artist tabs hand this to
 * Shuffle and the total time, and only Shuffle ever needs the flat copy (made on first indexed access).
 */
internal class GroupSongs<G>(private val groups: List<G>, private val songsOf: (G) -> List<Song>) : AbstractList<Song>() {
    override val size: Int = groups.sumOf { songsOf(it).size }
    private val flat by lazy(LazyThreadSafetyMode.PUBLICATION) { groups.flatMap(songsOf) }
    override fun get(index: Int): Song = flat[index]
    override fun iterator(): Iterator<Song> = groups.asSequence().flatMap { songsOf(it).asSequence() }.iterator()

    // Identity: the groups list already decides [HomeTabState] equality, so comparing every song again is wasted work.
    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = System.identityHashCode(this)
}

data class HomeHeaderState(val userName: String? = null, val isSyncing: Boolean = false)

class HomeViewModel(
    private val library: LibraryRepository,
    private val playlistRepo: PlaylistRepository,
    private val settingsRepo: SettingsRepository,
    private val stats: StatsRepository,
    /** Where grouping, sorting and search run; tests pass a test dispatcher so the debounce runs on virtual time. */
    private val compute: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    fun setQuery(q: String) { _query.value = q }

    private val settings = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val header: StateFlow<HomeHeaderState> = combine(settingsRepo.settings, library.isSyncing) { s, syncing ->
        HomeHeaderState(s.userName.trim().takeUnless { Placeholders.isDefaultUserName(it) }, syncing)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeHeaderState())

    private data class Lib(val songs: List<Song>, val albums: List<AlbumGroup>, val artists: List<ArtistGroup>, val index: LibrarySearchIndex)

    // Built once and kept for the life of the view model, not per tab and per subscription: every tab flow used to
    // re-run the grouping and build its own search index each time the tab was shown (and the first frame after a
    // switch had no data yet). Now the tabs just read the shared, already built library. The search index is the
    // repository's (shared with the Home search), folded once per library change.
    private val libState = combine(library.searchIndex, library.artistImages, SplitRules.artist) { index, images, _ ->
        val songs = index.songs
        val albums = AlbumGrouper.build(songs)
        Lib(songs, albums, ArtistGrouper.build(songs, albums, images), index)
    }.flowOn(compute).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val lib = libState.filterNotNull()

    private val sorts = settingsRepo.settings.map { it.sorts() }

    /**
     * The query the tabs match: a non-blank one waits [SEARCH_DEBOUNCE_MS] (like the Home search), a blank one
     * applies at once. The tabs' [HomeTabState.query] is this one, so "no results for …" names what was matched.
     */
    @OptIn(FlowPreview::class)
    private val tabQuery = _query.debounce { if (it.isBlank()) 0L else SEARCH_DEBOUNCE_MS }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    /** The songs sort, with the play counts only while the sort is by plays (so playback does not re-run the search). */
    private data class SongSortInput(val sort: TabSort, val snap: StatsSnapshot?)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val songSort: Flow<SongSortInput> = sorts.map { it.getValue(LibraryTab.Songs) }.distinctUntilChanged().flatMapLatest { ts ->
        if (SongSort.fromStorage(ts.key) == SongSort.Plays) stats.snapshot.map { SongSortInput(ts, it) } else flowOf(SongSortInput(ts, null))
    }

    /** Plays sort through the stats activity view (audit/data §6.3), not the title fallback. */
    private fun playsOrder(index: LibrarySearchIndex, ascending: Boolean, snap: StatsSnapshot): LibrarySearchIndex.SongOrder =
        index.orderedBy { list ->
            LibrarySorter.sortSongs(list, SongSort.Plays, ascending) { l2, view -> StatsAggregates.applyActivityView(snap, l2, view) }
        }

    /** The plays order and counts for one index, direction and snapshot; computed once, not per keystroke. */
    private class PlaysOrder(val index: LibrarySearchIndex, val ascending: Boolean, val snap: StatsSnapshot, val order: LibrarySearchIndex.SongOrder, val counts: Map<Long, Int>)

    // mapLatest runs one block at a time (it cancels and joins the previous one), so these caches are never raced.
    @OptIn(ExperimentalCoroutinesApi::class)
    val songs: StateFlow<HomeTabState> = run {
        var plays: PlaysOrder? = null
        combine(lib, tabQuery, songSort, ::Triple).mapLatest { (l, q, input) ->
            val ts = input.sort
            val sort = SongSort.fromStorage(ts.key)
            val snap = input.snap
            val (order, counts) = if (sort == SongSort.Plays && snap != null) {
                // Plays sort goes through the stats activity view (audit/data §6.3), not the title fallback. With a
                // query, relevance stays the primary order and plays only order equally relevant songs.
                val p = plays?.takeIf { it.index === l.index && it.ascending == ts.ascending && it.snap === snap }
                    ?: PlaysOrder(l.index, ts.ascending, snap, playsOrder(l.index, ts.ascending, snap), snap.songs.mapValues { it.value.plays })
                        .also { plays = it }
                p.order to p.counts
            } else l.index.sortedOrder(sort, ts.ascending) to emptyMap()
            val res = l.index.searchSongsCancellable(q, order)
            HomeTabState(LibraryTab.Songs, q, ts, songs = res, totalCount = l.songs.size, loaded = true, playCounts = counts)
        }.flowOn(compute).stateIn(viewModelScope, SharingStarted.Eagerly, HomeTabState(LibraryTab.Songs))
    }

    // Album and artist groups are folded once per library change and sort (reusing unchanged groups' folds), not per
    // keystroke; a keystroke only compares.
    @OptIn(ExperimentalCoroutinesApi::class)
    val albums: StateFlow<HomeTabState> = run {
        val folds = SearchTargetCache.albums()
        val matchers = combine(lib, sorts.map { it.getValue(LibraryTab.Albums) }.distinctUntilChanged(), ::Pair).mapLatest { (l, ts) ->
            val ctx = currentCoroutineContext()
            Triple(l, ts, folds.matcher(LibrarySorter.sortAlbums(l.albums, AlbumSort.fromStorage(ts.key), ts.ascending)) { ctx.ensureActive() })
        }
        combine(matchers, tabQuery, ::Pair).mapLatest { (m, q) ->
            val (l, ts, matcher) = m
            val res = matcher.searchCancellable(q)
            HomeTabState(LibraryTab.Albums, q, ts, albums = res, songs = GroupSongs(res) { it.songs }, totalCount = l.albums.size, loaded = true)
        }.flowOn(compute).stateIn(viewModelScope, SharingStarted.Eagerly, HomeTabState(LibraryTab.Albums))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val artists: StateFlow<HomeTabState> = run {
        val folds = SearchTargetCache.artists()
        val matchers = combine(lib, sorts.map { it.getValue(LibraryTab.Artists) }.distinctUntilChanged(), ::Pair).mapLatest { (l, ts) ->
            val ctx = currentCoroutineContext()
            Triple(l, ts, folds.matcher(LibrarySorter.sortArtists(l.artists, ArtistSort.fromStorage(ts.key), ts.ascending)) { ctx.ensureActive() })
        }
        combine(matchers, tabQuery, ::Pair).mapLatest { (m, q) ->
            val (l, ts, matcher) = m
            val res = matcher.searchCancellable(q)
            HomeTabState(LibraryTab.Artists, q, ts, artists = res, songs = GroupSongs(res) { it.songs }, totalCount = l.artists.size, loaded = true)
        }.flowOn(compute).stateIn(viewModelScope, SharingStarted.Eagerly, HomeTabState(LibraryTab.Artists))
    }

    val playlists: StateFlow<HomeTabState> = combine(library.allSongs, playlistRepo.playlists, tabQuery, sorts) { all, pls, q, s ->
        val ts = s.getValue(LibraryTab.Playlists)
        val ids = all.mapTo(HashSet()) { it.id }
        // Sort first: the filter ranks by relevance and keeps the sort only between equally relevant playlists.
        val res = LibrarySearchIndex.filterPlaylists(LibrarySorter.sortPlaylists(pls, PlaylistSort.fromStorage(ts.key), ts.ascending, ids), q)
        HomeTabState(LibraryTab.Playlists, q, ts, playlists = res, totalCount = pls.size, loaded = true, librarySongIds = ids)
    }.flowOn(compute).stateIn(viewModelScope, SharingStarted.Eagerly, HomeTabState(LibraryTab.Playlists))

    /** UI-12 sync banner, computed once at startup (LIB-21). */
    private val _syncBanner = MutableStateFlow(false)
    val syncBanner: StateFlow<Boolean> = _syncBanner.asStateFlow()

    init {
        viewModelScope.launch { _syncBanner.value = (library as? LibraryRepositoryImpl)?.shouldShowSyncReminder() == true }
    }

    /** "Remind me next month": postpone = now + 30 d (LIB-21). */
    fun postponeSyncReminder() {
        _syncBanner.value = false
        viewModelScope.launch { (library as? LibraryRepositoryImpl)?.postponeSyncReminder() }
    }

    /** LIB-04 sync; hides the banner first (UI-12). */
    suspend fun sync(): SyncOutcome {
        _syncBanner.value = false
        return library.sync()
    }

    /** Home "Scan library" button: runs a sync that outlives the dashboard composition. No-op while one is running. */
    fun scanLibrary() {
        viewModelScope.launch {
            if (!library.isSyncing.first()) sync()
        }
    }

    /** Songs and podcasts that appear in any of [pls] (header Shuffle on the Playlists tab). */
    private suspend fun songsIn(pls: List<Playlist>): List<Song> {
        val ids = pls.flatMapTo(HashSet()) { it.songIds }
        return library.allSongs.first().filter { it.id in ids }
    }

    /**
     * Header Shuffle: shuffles the songs of [tab] for the query in the field now. The tabs show results for the
     * debounced query, so within [SEARCH_DEBOUNCE_MS] of typing they are computed here first (off the main thread).
     * Runs in the view model's scope, so the tap is not lost if the screen leaves meanwhile.
     */
    fun shuffleTab(tab: LibraryTab, playback: PlaybackConnection) {
        viewModelScope.launch {
            val songs = currentSongs(tab)
            if (songs.isNotEmpty()) playback.playShuffled(songs)
        }
    }

    /** The songs of [tab] for the current query: the shown ones when they belong to it, else computed now. */
    suspend fun currentSongs(tab: LibraryTab): List<Song> {
        val q = _query.value
        val shown = stateFor(tab).value
        if (shown.loaded && shown.query == q) return if (tab == LibraryTab.Playlists) songsIn(shown.playlists) else shown.songs
        return withContext(compute) {
            val l = lib.first()
            val ts = sorts.first().getValue(tab)
            when (tab) {
                LibraryTab.Songs -> {
                    val sort = SongSort.fromStorage(ts.key)
                    val snap = songSort.first().snap
                    val order = if (sort == SongSort.Plays && snap != null) playsOrder(l.index, ts.ascending, snap)
                    else l.index.sortedOrder(sort, ts.ascending)
                    l.index.searchSongsCancellable(q, order)
                }
                LibraryTab.Albums -> l.index.searchAlbums(l.albums, q, AlbumSort.fromStorage(ts.key), ts.ascending).flatMap { it.songs }
                LibraryTab.Artists -> l.index.searchArtists(l.artists, q, ArtistSort.fromStorage(ts.key), ts.ascending).flatMap { it.songs }
                LibraryTab.Playlists -> {
                    val ids = library.allSongs.first().mapTo(HashSet()) { it.id }
                    val pls = playlistRepo.playlists.first()
                    songsIn(LibrarySearchIndex.filterPlaylists(LibrarySorter.sortPlaylists(pls, PlaylistSort.fromStorage(ts.key), ts.ascending, ids), q))
                }
            }
        }
    }

    fun stateFor(tab: LibraryTab): StateFlow<HomeTabState> = when (tab) {
        LibraryTab.Songs -> songs
        LibraryTab.Albums -> albums
        LibraryTab.Artists -> artists
        LibraryTab.Playlists -> playlists
    }

    /** Applies and persists a sort choice. A changed song sort uses [LibrarySorter.directionOnSortChange]. */
    fun setSort(tab: LibraryTab, key: String, ascending: Boolean? = null) {
        val current = settings.value?.sorts()?.get(tab) ?: return
        viewModelScope.launch {
            when (tab) {
                LibraryTab.Songs -> {
                    val prev = SongSort.fromStorage(current.key); val next = SongSort.fromStorage(key)
                    val asc = ascending ?: LibrarySorter.directionOnSortChange(prev, next, current.ascending)
                    settingsRepo.setSongSort(next, asc)
                    // song_activity_view is derived from the songs sort and stored for Flutter backup parity.
                    settingsRepo.setSongActivityView(
                        when {
                            next != SongSort.Plays -> SongActivityView.All
                            asc -> SongActivityView.LeastPlayed
                            else -> SongActivityView.MostPlayed
                        },
                    )
                }
                LibraryTab.Albums -> settingsRepo.setAlbumSort(AlbumSort.fromStorage(key), ascending ?: current.ascending)
                LibraryTab.Artists -> settingsRepo.setArtistSort(ArtistSort.fromStorage(key), ascending ?: current.ascending)
                LibraryTab.Playlists -> settingsRepo.setPlaylistSort(PlaylistSort.fromStorage(key), ascending ?: current.ascending)
            }
        }
    }

    private fun AppSettings.sorts(): Map<LibraryTab, TabSort> = mapOf(
        LibraryTab.Songs to TabSort(songSortBy.storageName, songSortAscending),
        LibraryTab.Albums to TabSort(albumSortBy.storageName, albumSortAscending),
        LibraryTab.Artists to TabSort(artistSortBy.storageName, artistSortAscending),
        LibraryTab.Playlists to TabSort(playlistSortBy.storageName, playlistSortAscending),
    )
}

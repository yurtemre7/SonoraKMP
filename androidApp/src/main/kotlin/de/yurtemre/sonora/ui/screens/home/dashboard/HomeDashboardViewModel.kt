package de.yurtemre.sonora.ui.screens.home.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.library.DustOff
import de.yurtemre.sonora.shared.library.JumpBackIn
import de.yurtemre.sonora.shared.library.JumpBackItem
import de.yurtemre.sonora.shared.library.LibrarySearchIndex
import de.yurtemre.sonora.shared.library.Recommendations
import de.yurtemre.sonora.shared.library.TimeOfDayMix
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.FavoritesRepository
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.stats.HomeGlance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone

/** Home dashboard rows. Lazy (only while the dashboard is on screen), unlike the eager library `HomeViewModel`. */
/** Debounce applied to a non-blank search query before it is matched. */
internal const val SEARCH_DEBOUNCE_MS = 250L

/**
 * The Home search pipeline: nothing while [active] is false, otherwise [songs] matched against [query] with
 * [LibrarySearchIndex]. A non-blank query is debounced by [SEARCH_DEBOUNCE_MS]; a blank one (all songs, by title)
 * and library changes apply at once. The index is rebuilt only when the song list changes.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
internal fun searchResultsFlow(songs: Flow<List<Song>>, query: Flow<String>, active: Flow<Boolean>): Flow<List<Song>> =
    active.distinctUntilChanged().flatMapLatest { on ->
        if (!on) {
            flowOf(emptyList())
        } else {
            val debounced = query.debounce { if (it.isBlank()) 0L else SEARCH_DEBOUNCE_MS }.distinctUntilChanged()
            var index: LibrarySearchIndex? = null
            var indexed: List<Song>? = null
            combine(songs, debounced) { list, q -> list to q }.mapLatest { (list, q) ->
                val idx = index?.takeIf { indexed === list } ?: LibrarySearchIndex(list).also { index = it; indexed = list }
                idx.searchSongs(q)
            }
        }
    }

/** Time-of-day mix for the Home card: the slot it was built for and its songs. */
data class TimeMixUi(val slot: TimeOfDayMix.Slot, val songs: List<Song>)

/** A playable shuffle target: the songs plus the playlist id when it came from a playlist. */
data class ShuffleTarget(val songs: List<Song>, val playlistId: String? = null)

class HomeDashboardViewModel(
    private val library: LibraryRepository,
    stats: StatsRepository,
    clock: Clock,
    private val playlists: PlaylistRepository,
    favorites: FavoritesRepository,
) : ViewModel() {
    private val _query = MutableStateFlow("")
    /** The text in the Home search field. */
    val query: StateFlow<String> = _query
    fun setQuery(q: String) { _query.value = q }

    private val _searchActive = MutableStateFlow(true)

    /**
     * Tells the view model whether the search panel is on screen; while it is not, [searchResults] stays empty and does
     * no work. Defaults to active so callers that never report it keep the previous behaviour.
     */
    fun setSearchActive(active: Boolean) { _searchActive.value = active }

    /**
     * Songs matching [query] (title, artist, album); every song, by title, while the query is blank. Typing is
     * debounced by [SEARCH_DEBOUNCE_MS] and superseded searches are cancelled.
     */
    val searchResults: StateFlow<List<Song>> = searchResultsFlow(library.songs, _query, _searchActive)
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Favourite songs, most recently favourited first. */
    val favoriteSongs: StateFlow<List<Song>> = combine(library.songs, favorites.favoriteSongs) { songs, favs ->
        songs.filter { it.id in favs }.sortedByDescending { favs[it.id] ?: 0L }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recommended: StateFlow<List<Song>> = combine(library.songs, stats.snapshot) { songs, snap ->
        Recommendations.recommended(songs, snap, clock.nowMs())
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Stats at a glance + favourite song for the Home cards; null until the first emission. */
    val glance: StateFlow<HomeGlance?> = combine(library.songs, stats.snapshot) { songs, snap ->
        HomeGlance.from(snap, songs)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Slot is taken from the local hour when the snapshot/library changes, which is fresh enough for a Home card. */
    val timeMix: StateFlow<TimeMixUi?> = combine(library.songs, stats.snapshot) { songs, snap ->
        val now = clock.nowMs()
        val zone = TimeZone.currentSystemDefault()
        val hour = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).hour
        val slot = TimeOfDayMix.slotFor(hour)
        TimeMixUi(slot, TimeOfDayMix.songs(songs, snap, slot, zone, now))
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Up to three recently played albums for "Jump back in". */
    val jumpBack: StateFlow<List<JumpBackItem>> = combine(library.songs, stats.snapshot) { songs, snap ->
        JumpBackIn.recentAlbums(songs, snap, 3)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Once-loved songs unplayed for 90+ days for "Dust off"; empty hides the section. */
    val dustOff: StateFlow<List<Song>> = combine(library.songs, stats.snapshot, favorites.favoriteSongs) { songs, snap, favs ->
        DustOff.songs(songs, snap, favs.keys, clock.nowMs())
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** True when at least one playlist resolves to a library song (enables the Playlists quick action). */
    val hasPlayablePlaylist: StateFlow<Boolean> = combine(library.songs, playlists.playlists) { songs, pls ->
        val ids = songs.mapTo(HashSet()) { it.id }
        pls.any { p -> p.songIds.any { it in ids } }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Random target for a tile's quick action; null when there is nothing to play. */
    suspend fun randomTarget(tab: de.yurtemre.sonora.ui.navigation.LibraryTab): ShuffleTarget? = withContext(Dispatchers.Default) {
        val songs = library.songs.first()
        when (tab) {
            de.yurtemre.sonora.ui.navigation.LibraryTab.Songs -> songs.takeIf { it.isNotEmpty() }?.let { ShuffleTarget(it) }
            de.yurtemre.sonora.ui.navigation.LibraryTab.Albums ->
                AlbumGrouper.build(songs).randomOrNull()?.songs?.takeIf { it.isNotEmpty() }?.let { ShuffleTarget(it) }
            de.yurtemre.sonora.ui.navigation.LibraryTab.Artists ->
                songs.groupBy { it.artist }.values.toList().randomOrNull()?.let { ShuffleTarget(it) }
            de.yurtemre.sonora.ui.navigation.LibraryTab.Playlists -> {
                val byId = songs.associateBy { it.id }
                playlists.playlists.first().mapNotNull { p ->
                    val resolved = p.songIds.mapNotNull { byId[it] }
                    if (resolved.isEmpty()) null else ShuffleTarget(resolved, p.id)
                }.randomOrNull()
            }
        }
    }
}

package de.yurtemre.sonora.ui.screens.home.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.library.DustOff
import de.yurtemre.sonora.shared.library.LibrarySearchIndex
import de.yurtemre.sonora.shared.library.Recommendations
import de.yurtemre.sonora.shared.library.SearchMatcher
import de.yurtemre.sonora.shared.model.SongSort
import de.yurtemre.sonora.shared.library.TimeOfDayMix
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.FavoritesRepository
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.home.Bookmarks
import de.yurtemre.sonora.shared.home.DayBlock
import de.yurtemre.sonora.shared.home.DayLog
import de.yurtemre.sonora.shared.home.PageFacts
import de.yurtemre.sonora.shared.home.ShelfRecord
import de.yurtemre.sonora.shared.home.Shelves
import de.yurtemre.sonora.shared.home.WordMix
import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.model.AlbumRef
import de.yurtemre.sonora.shared.model.HomeShelf
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.repo.api.DIARY_START_LIMIT
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import de.yurtemre.sonora.shared.stats.HomeGlance
import de.yurtemre.sonora.shared.stats.ListeningDiary
import de.yurtemre.sonora.ui.navigation.LibraryTab
import kotlin.time.Instant
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.shareIn
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlinx.coroutines.CoroutineDispatcher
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone

/** Debounce applied to a non-blank search query before it is matched. */
internal const val SEARCH_DEBOUNCE_MS = 250L

/** The Home search results and the query they were matched for (Play and Shuffle check that it is still current). */
data class SearchResults(
    val query: String,
    val songs: List<Song>,
    /** Podcasts matching the query, listed apart; none for a blank one. */
    val podcasts: List<Song> = emptyList(),
)

/**
 * The Home search pipeline: null while [active] is false and until the first result (so the panel can tell "still
 * loading" from "no results"), otherwise the songs of the latest [index] matching [query]. A non-blank query is
 * debounced by [SEARCH_DEBOUNCE_MS]; a blank one (all songs, by title) and a new index apply at once, and a newer
 * query or index cancels the search in flight.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
internal fun searchResultsFlow(
    index: Flow<LibrarySearchIndex>, query: Flow<String>, active: Flow<Boolean>, podcasts: Flow<List<Song>> = flowOf(emptyList()),
): Flow<SearchResults?> =
    active.distinctUntilChanged().flatMapLatest { on ->
        if (!on) {
            flowOf(null)
        } else {
            val debounced = query.debounce { if (it.isBlank()) 0L else SEARCH_DEBOUNCE_MS }.distinctUntilChanged()
            combine(index, debounced, podcasts.map { SearchMatcher.songs(it) }, ::Triple).mapLatest { (idx, q, shows) ->
                SearchResults(q, idx.search(q), if (q.isBlank()) emptyList() else shows.searchCancellable(q))
            }
        }
    }

/** The Home search's songs for [query]: every song by title when blank. Cancellable. */
internal suspend fun LibrarySearchIndex.search(query: String): List<Song> =
    searchSongsCancellable(query, sortedOrder(SongSort.Title, true))

/** A playlist with the songs of it that are in the library. */
data class PlaylistUi(val id: String, val name: String, val songs: List<Song>)

/** What the home screens are made of. */
data class HomeUi(
    val songCount: Int,
    /** Plays, listening time, top artist and the favourite song. */
    val glance: HomeGlance,
    val recordCount: Int,
    val slot: TimeOfDayMix.Slot,
    val shelves: Map<HomeShelf, List<ShelfRecord>>,
    /** Most recently favourited first. */
    val favorites: List<Song>,
    val recommended: List<Song>,
    /** Songs usually played at this time of day. */
    val timeMix: List<Song>,
    /** Once loved, not played for 90 days or more. */
    val dustOff: List<Song>,
    val playlists: List<PlaylistUi>,
    /** The album left in the middle last. */
    val leftOff: ShelfRecord?,
    val today: ShelfRecord?,
    val oneLeft: PageFacts.OneLeft?,
    val week: PageFacts.Week?,
    val yearAgo: ShelfRecord?,
    /** Every album, loose songs included. */
    val records: List<ShelfRecord>,
    /** What was played on each of the last seven days; a day without music is missing. */
    val days: Map<LocalDate, List<DayBlock>>,
    val now: LocalDateTime,
    /** What is usually played in the parts of today that are still to come. */
    val later: List<Pair<TimeOfDayMix.Slot, List<Song>>>,
)

/** A playable shuffle target: the songs plus the playlist id when it came from a playlist. */
data class ShuffleTarget(val songs: List<Song>, val playlistId: String? = null)

/** The data of Home. Lazy (only while Home is on screen), unlike the eager library `HomeViewModel`. */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeDashboardViewModel(
    private val library: LibraryRepository,
    private val stats: StatsRepository,
    private val clock: Clock,
    private val playlists: PlaylistRepository,
    favorites: FavoritesRepository,
    /** The user's own shelf and the words last chosen (`HomePrefs`). */
    handpicked: Flow<List<AlbumRef>> = flowOf(emptyList()),
    wordChoice: Flow<WordMix.Choice?> = flowOf(null),
    /** Where search and the section rows are computed; tests pass a test dispatcher to run on virtual time. */
    private val compute: CoroutineDispatcher = Dispatchers.Default,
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
     * Songs matching [query] (title, artist, album, album artist, genre, year) with the query they belong to; every
     * song, by title, while the query is blank; null while loading or inactive. Typing is debounced by
     * [SEARCH_DEBOUNCE_MS] and superseded searches are cancelled. Uses the repository's shared index.
     */
    val searchResults: StateFlow<SearchResults?> = searchResultsFlow(library.searchIndex, _query, _searchActive, library.podcasts)
        .flowOn(compute).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * The results for [query] right now, skipping the debounce: Play and Shuffle use this when the shown results
     * still belong to an older query.
     */
    suspend fun resultsFor(query: String): List<Song> {
        searchResults.value?.takeIf { it.query == query }?.let { return it.songs }
        return withContext(compute) { library.searchIndex.first().search(query) }
    }

    /**
     * Search Play / Shuffle: plays the songs of [query] (see [resultsFor]) narrowed by [filter], first to last or
     * shuffled. Runs in the view model's scope, so the tap is not lost if the search panel closes meanwhile.
     */
    fun playResults(query: String, shuffle: Boolean, playback: PlaybackConnection, filter: (List<Song>) -> List<Song>) {
        viewModelScope.launch {
            val songs = filter(resultsFor(query))
            when {
                songs.isEmpty() -> Unit
                shuffle -> playback.playShuffled(songs)
                else -> playback.playSong(songs.first(), songs)
            }
        }
    }

    /** Bumped by [visit]. */
    private val visits = MutableStateFlow(0)

    /**
     * Home came on screen. What it shows is worked out now and then stays as it is: a record must not wander off under
     * the finger because a song on it was just counted as played. Only the library, the favourites and the user's own
     * shelf change it in between.
     */
    fun visit() { visits.value++ }

    private class Base(val songs: List<Song>, val all: List<Song>, val favorites: Map<Long, Long>, val stats: StatsSnapshot, val nowMs: Long)

    private val base: Flow<Base> = combine(library.songs, library.allSongs, favorites.favoriteSongs, visits) { songs, all, favs, _ -> Triple(songs, all, favs) }
        .mapLatest { (songs, all, favs) -> Base(songs, all, favs, stats.currentSnapshot(), clock.nowMs()) }
        .flowOn(compute).shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    /** Everything on Home except the words and the weekly mix; null until it was worked out for the first time. */
    val home: StateFlow<HomeUi?> = combine(base, playlists.playlists, handpicked.distinctUntilChanged(), ::Triple)
        .mapLatest { (b, lists, picked) -> build(b, lists, picked) }
        .flowOn(compute).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private suspend fun build(b: Base, lists: List<Playlist>, picked: List<AlbumRef>): HomeUi {
        val zone = TimeZone.currentSystemDefault()
        val time = Instant.fromEpochMilliseconds(b.nowMs).toLocalDateTime(zone)
        val day = time.date.toEpochDays()
        val events = stats.playEventsBetween(b.nowMs - Bookmarks.WINDOW_MS, Long.MAX_VALUE, DIARY_START_LIMIT)
        val weekStart = ListeningDiary.dayBoundsMs(time.date.minus(DatePeriod(days = 6)), zone).first
        val yearAgo = ListeningDiary.onThisDayDates(time.date, time.date.year - 1).firstOrNull()?.let {
            val (from, to) = ListeningDiary.dayBoundsMs(it, zone)
            stats.playEventsBetween(from, to)
        }.orEmpty()
        val albums = AlbumGrouper.build(b.songs)
        currentCoroutineContext().ensureActive()
        val records = Shelves.records(albums, b.stats, Bookmarks.find(events, albums.filterNot { Placeholders.isUnknownAlbum(it.name) }))
        val slot = TimeOfDayMix.slotFor(time.hour)
        val byId = b.all.associateBy { it.id }
        currentCoroutineContext().ensureActive()
        val favorites = b.songs.filter { it.id in b.favorites }.sortedByDescending { b.favorites[it.id] ?: 0L }
        return HomeUi(
            songCount = b.songs.size,
            glance = HomeGlance.from(b.stats, b.songs).let { it.copy(favorite = it.favorite ?: favorites.firstOrNull()) },
            recordCount = records.count { it.isKnown },
            slot = slot,
            shelves = Shelves.sort(records, b.favorites.keys, picked, b.nowMs, day),
            favorites = favorites,
            recommended = Recommendations.recommended(b.songs, b.stats, b.nowMs),
            timeMix = TimeOfDayMix.songs(b.songs, b.stats, slot, zone, b.nowMs),
            dustOff = DustOff.songs(b.songs, b.stats, b.favorites.keys, b.nowMs),
            playlists = lists.mapNotNull { p ->
                p.songIds.mapNotNull(byId::get).takeIf { it.isNotEmpty() }?.let { PlaylistUi(p.id, p.name, it) }
            },
            leftOff = records.filter { it.bookmark != null }.maxByOrNull { it.bookmark!!.leftAtMs },
            today = PageFacts.recordOfTheDay(records, b.nowMs, day),
            oneLeft = PageFacts.oneLeft(records, b.stats, day),
            week = PageFacts.week(events, time.date, zone),
            yearAgo = PageFacts.mostHeard(yearAgo, records),
            records = records,
            days = DayLog.blocks(events.filter { it.startedAtMs >= weekStart }, records, zone),
            now = time,
            // Night comes last, also when it is already past midnight: then nothing of the day is left.
            later = (if (slot == TimeOfDayMix.Slot.Night) emptyList() else TimeOfDayMix.Slot.entries.drop(slot.ordinal + 1))
                .map { it to TimeOfDayMix.songs(b.songs, b.stats, it, zone, b.nowMs) }.filter { it.second.isNotEmpty() },
        )
    }

    /** The words of the page and the songs they find. */
    val words: StateFlow<WordMix.Result?> = combine(
        base.mapLatest { WordMix.Index(it.songs, it.stats, it.favorites.keys, it.nowMs) }, wordChoice.distinctUntilChanged(),
    ) { index, choice -> index.result(choice) }
        .flowOn(compute).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Random target for a shuffle of the menu on Shuffle all; null when there is nothing to play. */
    suspend fun randomTarget(tab: LibraryTab): ShuffleTarget? = withContext(compute) {
        val songs = library.songs.first()
        when (tab) {
            LibraryTab.Songs -> songs.takeIf { it.isNotEmpty() }?.let { ShuffleTarget(it) }
            LibraryTab.Albums ->
                AlbumGrouper.build(songs).randomOrNull()?.songs?.takeIf { it.isNotEmpty() }?.let { ShuffleTarget(it) }
            LibraryTab.Artists ->
                songs.groupBy { it.artist }.values.toList().randomOrNull()?.let { ShuffleTarget(it) }
            LibraryTab.Playlists -> {
                val byId = library.allSongs.first().associateBy { it.id }
                playlists.playlists.first().mapNotNull { p ->
                    val resolved = p.songIds.mapNotNull { byId[it] }
                    if (resolved.isEmpty()) null else ShuffleTarget(resolved, p.id)
                }.randomOrNull()
            }
        }
    }
}

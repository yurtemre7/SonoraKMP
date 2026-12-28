package de.yurtemre.sonora.ui.screens.home.dashboard

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.library.SearchFilters
import de.yurtemre.sonora.shared.library.SearchQuickFilter
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.FavoritesRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.components.SonoraInsets
import de.yurtemre.sonora.ui.components.SectionHeader
import de.yurtemre.sonora.ui.components.SongRow
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.navigation.albumKeyOf
import de.yurtemre.sonora.ui.navigation.artistKeyOf
import de.yurtemre.sonora.ui.screens.home.SearchField
import de.yurtemre.sonora.ui.sheets.SongActionsHost
import de.yurtemre.sonora.ui.sheets.rememberSongActionsState
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * The search layer of the Home dashboard, opened by pulling the dashboard down or by its button. Lists the songs
 * matching the query and active quick filters; shows local recent searches when the query is blank. [results] is
 * null until the first result; while a newer query waits for its debounce the older results stay on screen (count
 * faded), and Play / Shuffle go through [play], which uses the current query's songs (computing them if the shown
 * ones are older) in a scope that outlives the panel; it gets the query, whether to shuffle and the quick filters.
 * A long press on a song opens the usual song menu; [onNavigate] opens its album or artist.
 */
@Composable
fun HomeSearchPanel(
    query: String,
    results: SearchResults?,
    play: (query: String, shuffle: Boolean, filter: (List<Song>) -> List<Song>) -> Unit,
    playback: PlaybackConnection,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    onNavigate: (NavKey) -> Unit,
    modifier: Modifier = Modifier,
    settingsRepo: SettingsRepository = koinInject(),
    favoritesRepo: FavoritesRepository = koinInject(),
    statsRepo: StatsRepository = koinInject(),
) {
    BackHandler(onBack = onClose)
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val actions = rememberSongActionsState()
    val snackbar = remember { SnackbarHostState() }
    val history by settingsRepo.searchHistory.collectAsStateWithLifecycle(emptyList())
    val favIds by remember(favoritesRepo) { favoritesRepo.favoriteSongs.map { it.keys } }
        .collectAsStateWithLifecycle(emptySet())
    val playedIds by remember(statsRepo) {
        statsRepo.snapshot.map { snap -> snap.songs.filterValues { it.plays > 0 }.keys }
    }.collectAsStateWithLifecycle(emptySet())
    var activeFilters by rememberSaveable(stateSaver = QuickFiltersSaver) { mutableStateOf(emptySet<SearchQuickFilter>()) }
    // Keeps the last results while the panel fades out (the view model drops them as soon as it is closed).
    var last by remember { mutableStateOf<SearchResults?>(null) }
    LaunchedEffect(results) { if (results != null) last = results }
    val current = results ?: last
    val filtered = remember(current, activeFilters, favIds, playedIds) {
        current?.let { SearchFilters.apply(it.songs, activeFilters, favIds, playedIds) }
    }
    val podcasts = remember(current, activeFilters, favIds, playedIds) {
        current?.let { SearchFilters.apply(it.podcasts, activeFilters, favIds, playedIds) }.orEmpty()
    }
    var allPodcasts by rememberSaveable(query) { mutableStateOf(false) }
    val stale = current != null && current.query != query
    val countAlpha by animateFloatAsState(if (stale) 0.5f else 1f, label = "searchCountAlpha")

    fun playCurrent(shuffle: Boolean) {
        val filters = activeFilters; val favs = favIds; val played = playedIds
        play(query, shuffle) { SearchFilters.apply(it, filters, favs, played) }
    }

    fun saveQueryIfNeeded() {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) scope.launch { settingsRepo.addSearchHistory(trimmed) }
    }

    @Composable
    fun ResultRow(song: Song, list: List<Song>) = SongRow(
        title = song.displayTitle(),
        artist = song.artist,
        durationMs = song.durationMs,
        artwork = song.artworkPath,
        showArtwork = true,
        onClick = { saveQueryIfNeeded(); focus.clearFocus(); playback.playSong(song, list) },
        onMoreClick = { focus.clearFocus(); actions.show(song) },
    )

    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
      Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(SonoraInsets.top).imePadding()) {
            SearchField(query, onQueryChange, onClose, onSearchSubmit = ::saveQueryIfNeeded)
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SearchQuickFilter.entries.forEach { filter ->
                    val selected = filter in activeFilters
                    FilterChip(
                        selected = selected,
                        onClick = { activeFilters = if (selected) activeFilters - filter else activeFilters + filter },
                        label = { Text(searchFilterLabel(filter)) },
                    )
                }
            }
            if (query.isBlank() && history.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.search_recent_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { scope.launch { settingsRepo.clearSearchHistory() } }) {
                        Text(stringResource(R.string.search_recent_clear))
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    history.forEach { recent ->
                        InputChip(
                            selected = false,
                            onClick = { onQueryChange(recent) },
                            label = { Text(recent) },
                            leadingIcon = { Icon(Icons.Rounded.History, null, Modifier.size(16.dp)) },
                            trailingIcon = {
                                IconButton(
                                    onClick = { scope.launch { settingsRepo.removeSearchHistory(recent) } },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(Icons.Rounded.Close, stringResource(R.string.search_recent_remove), Modifier.size(14.dp))
                                }
                            },
                        )
                    }
                }
            }
            if (filtered == null) {
                // Still loading: no "No results" before the first result.
            } else if (filtered.isEmpty() && podcasts.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Rounded.SearchOff,
                        title = stringResource(R.string.home_search_no_results),
                    )
                }
            } else {
                if (filtered.isNotEmpty()) Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        pluralStringResource(R.plurals.home_search_count, filtered.size, filtered.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).graphicsLayer { alpha = countAlpha },
                    )
                    FilledTonalButton(onClick = {
                        saveQueryIfNeeded(); focus.clearFocus()
                        playCurrent(shuffle = false)
                    }) {
                        Icon(Icons.Rounded.PlayArrow, null)
                        Text(stringResource(R.string.home_search_play), Modifier.padding(start = 4.dp))
                    }
                    Button(onClick = {
                        saveQueryIfNeeded(); focus.clearFocus()
                        playCurrent(shuffle = true)
                    }) {
                        Icon(Icons.Rounded.Shuffle, null)
                        Text(stringResource(R.string.home_search_shuffle), Modifier.padding(start = 4.dp))
                    }
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    // First, but only a few: below hundreds of songs nobody would find them.
                    if (podcasts.isNotEmpty()) {
                        item(key = "podcasts") {
                            SectionHeader(stringResource(R.string.podcasts_title), count = podcasts.size, trailing = {
                                if (podcasts.size > PODCASTS_SHOWN && !allPodcasts) TextButton(onClick = { allPodcasts = true }) {
                                    Text(stringResource(R.string.podcasts_search_all, podcasts.size))
                                }
                            })
                        }
                        items(if (allPodcasts) podcasts else podcasts.take(PODCASTS_SHOWN), key = { it.id }) { ResultRow(it, podcasts) }
                        if (filtered.isNotEmpty()) item(key = "songs") { SectionHeader(stringResource(R.string.nav_tab_songs)) }
                    }
                    items(filtered, key = { it.id }) { ResultRow(it, filtered) }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).imePadding())
      }
    }
    SongActionsHost(
        state = actions,
        snackbarHostState = snackbar,
        onGoToAlbum = { saveQueryIfNeeded(); onNavigate(albumKeyOf(it)) },
        onGoToArtist = { saveQueryIfNeeded(); onNavigate(artistKeyOf(it)) },
    )
}

/** Podcasts shown above the songs until the user asks for the rest. */
private const val PODCASTS_SHOWN = 3

@Composable
private fun searchFilterLabel(filter: SearchQuickFilter): String = stringResource(
    when (filter) {
        SearchQuickFilter.Favorites -> R.string.search_filter_favorites
        SearchQuickFilter.Lossless -> R.string.search_filter_lossless
        SearchQuickFilter.HasLyrics -> R.string.search_filter_has_lyrics
        SearchQuickFilter.NeverPlayed -> R.string.search_filter_never_played
    },
)

/** Saves the quick filters across rotation by their names. */
private val QuickFiltersSaver = listSaver<Set<SearchQuickFilter>, String>(
    save = { set -> set.map { it.name } },
    restore = { names -> names.mapNotNull { n -> SearchQuickFilter.entries.firstOrNull { it.name == n } }.toSet() },
)

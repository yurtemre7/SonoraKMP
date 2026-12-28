package de.yurtemre.sonora.ui.screens.home.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.RecordModeController
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.home.WordMix
import de.yurtemre.sonora.shared.library.WeeklyMixRepository
import de.yurtemre.sonora.shared.model.HomePrefs
import de.yurtemre.sonora.shared.model.HomeStyle
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.record.RecordSide
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.FavoritesRepository
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.components.SonoraInsets
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.navigation.Podcasts
import de.yurtemre.sonora.ui.navigation.Settings
import de.yurtemre.sonora.ui.navigation.SettingsHomeLayout
import de.yurtemre.sonora.ui.screens.home.HomeSearchRequest
import de.yurtemre.sonora.ui.screens.home.NameEditDialog
import de.yurtemre.sonora.ui.screens.home.dashboard.cards.CardsHome
import de.yurtemre.sonora.ui.screens.home.dashboard.day.DayHome
import de.yurtemre.sonora.ui.screens.home.dashboard.jukebox.JukeboxHome
import de.yurtemre.sonora.ui.screens.home.dashboard.page.PageHome
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.ShelfHome
import de.yurtemre.sonora.ui.screens.podcasts.PodcastNotice
import de.yurtemre.sonora.ui.screens.podcasts.rememberPodcastsToCheck
import de.yurtemre.sonora.ui.screens.weekly.WeeklyMixViewModel
import de.yurtemre.sonora.ui.sheets.TextInputDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** The songs of the weekly mix, refreshed when it is time. */
@Composable
internal fun rememberWeeklySongs(): List<Song> {
    val repo = koinInject<WeeklyMixRepository>()
    val library = koinInject<LibraryRepository>()
    val clock = koinInject<Clock>()
    val vm = viewModel { WeeklyMixViewModel(repo, library.songs.map { it.isNotEmpty() }, clock) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    LifecycleResumeEffect(vm) { vm.onResume(); onPauseOrDispose { } }
    return ui.songs
}

@Composable
internal fun homeDashboardViewModel(): HomeDashboardViewModel {
    val library = koinInject<LibraryRepository>()
    val stats = koinInject<StatsRepository>()
    val clock = koinInject<Clock>()
    val playlists = koinInject<PlaylistRepository>()
    val favorites = koinInject<FavoritesRepository>()
    val settings = koinInject<SettingsRepository>()
    return viewModel {
        val prefs = settings.settings.map { it.home }
        HomeDashboardViewModel(library, stats, clock, playlists, favorites, prefs.map { it.handpicked }, prefs.map { it.words })
    }
}

/**
 * Home: one of the screens the user picks from (see [HomeStyle]). This holds what they share: the data,
 * what the buttons do, the search panel, the choice on first use, and the two gestures (pull down for the search, swipe
 * up past the end for the Library).
 */
@Composable
fun HomeDashboard(
    userName: String,
    onOpenTab: (LibraryTab) -> Unit,
    onOpenLibrary: () -> Unit,
    onNavigate: (NavKey) -> Unit,
    modifier: Modifier = Modifier,
) {
    val library = koinInject<LibraryRepository>()
    val playback = koinInject<PlaybackConnection>()
    val recordMode = koinInject<RecordModeController>()
    val settings = koinInject<SettingsRepository>()
    val vm = homeDashboardViewModel()
    val home by vm.home.collectAsStateWithLifecycle()
    val words by vm.words.collectAsStateWithLifecycle()
    val prefs by remember(settings) { settings.settings.map { it.home }.distinctUntilChanged() }.collectAsStateWithLifecycle(null as HomePrefs?)
    val player = playback.player.collectAsStateWithLifecycle()
    val now by remember { derivedStateOf { player.value.let { NowLoaded(it.currentSong, it.isPlaying) } } }
    val weekly = rememberWeeklySongs()
    LifecycleResumeEffect(vm) { vm.visit(); onPauseOrDispose { } }

    val searchQuery by vm.query.collectAsStateWithLifecycle()
    val searchResults by vm.searchResults.collectAsStateWithLifecycle()
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(searchOpen) { vm.setSearchActive(searchOpen) }
    LaunchedEffect(Unit) { HomeSearchRequest.events.collect { searchOpen = true } }

    val scope = rememberCoroutineScope()
    val places = rememberSaveableStateHolder()
    var renaming by rememberSaveable { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val threshold = with(LocalDensity.current) { 72.dp.toPx() }
    val openLibrary by rememberUpdatedState(onOpenLibrary)
    val swipeUp = remember(threshold) {
        SwipeUpToLibrary(threshold) { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate); openLibrary() }
    }
    val pullDown = remember(threshold) {
        PullDownToSearch(threshold) { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate); searchOpen = true }
    }
    val openTab by rememberUpdatedState(onOpenTab)
    val navigate by rememberUpdatedState(onNavigate)
    val actions = remember(vm, playback, settings, scope) {
        HomeActions(
            navigate = { navigate(it) },
            openTab = { openTab(it) },
            openLibrary = { openLibrary() },
            search = { searchOpen = true },
            change = { navigate(SettingsHomeLayout) },
            settings = { navigate(Settings) },
            rename = { renaming = true },
            onPlay = { songs, index, position, playlistId ->
                songs.getOrNull(index)?.let { if (position > 0) playback.playSongFrom(it, songs, position) else playback.playSong(it, songs, playlistId) }
            },
            onShuffle = { songs, playlistId -> if (songs.isNotEmpty()) playback.playShuffled(songs, playlistId) },
            togglePlay = playback::togglePlayPause,
            playAsRecord = { songs, sideB -> recordMode.playAsRecord(songs, if (sideB) RecordSide.B else RecordSide.A) },
            shuffleAll = { scope.launch { playback.playShuffled(library.songs.first()) } },
            shuffleRandom = { tab -> scope.launch { vm.randomTarget(tab)?.let { playback.playShuffled(it.songs, it.playlistId) } } },
            editHandpicked = { change -> scope.launch { settings.editHandpicked(change) } },
            stockJukebox = { scope.launch { settings.setHomeJukebox(it) } },
            chooseWords = { scope.launch { settings.setHomeWords(it) } },
        )
    }

    Box(modifier.fillMaxSize().windowInsetsPadding(SonoraInsets.horizontal)) {
        val h = home
        val p = prefs
        val toCheck = rememberPodcastsToCheck()
        Column(Modifier.fillMaxSize()) {
            PodcastNotice(toCheck, onCheck = { onNavigate(Podcasts) }, Modifier.windowInsetsPadding(SonoraInsets.top))
            Box(
                Modifier.weight(1f).fillMaxWidth().then(if (toCheck > 0) Modifier.consumeWindowInsets(SonoraInsets.top) else Modifier)
                    .nestedScroll(swipeUp).nestedScroll(pullDown),
            ) {
                if (h == null || p == null || h.songCount == 0) NoMusic(actions, loaded = h != null)
                else {
                    val style = p.style ?: HomeStyle.Shelf
                    // Each style keeps its own place, also while the other one is used.
                    places.SaveableStateProvider(style.storageName) {
                        HomeInStyle(style, h, words, weekly, userName, p, now, actions)
                    }
                }
            }
        }
        if (h != null && h.songCount > 0 && p != null && p.asks) {
            HomeStyleChooser(h, words, weekly, userName, p) { scope.launch { settings.setHomeStyle(it) } }
        }
        // Outside the nested-scroll box above so scrolling the results never triggers the swipe up or pull down shortcuts.
        AnimatedVisibility(searchOpen, enter = fadeIn() + slideInVertically { -it / 8 }, exit = fadeOut() + slideOutVertically { -it / 8 }) {
            HomeSearchPanel(
                query = searchQuery,
                results = searchResults,
                play = { q, shuffle, filter -> vm.playResults(q, shuffle, playback, filter) },
                playback = playback,
                onQueryChange = vm::setQuery,
                onClose = { searchOpen = false; vm.setQuery("") },
                onNavigate = onNavigate,
            )
        }
    }
    if (renaming) {
        HomeNameDialog(prefs?.style ?: HomeStyle.Shelf, userName, prefs ?: HomePrefs(), settings, scope) { renaming = false }
    }
}

/** The real thing, also used for the miniatures the user picks from. */
@Composable
internal fun HomeInStyle(
    style: HomeStyle, home: HomeUi, words: WordMix.Result?, weekly: List<Song>, userName: String, prefs: HomePrefs,
    now: NowLoaded, actions: HomeActions,
) = when (style) {
    HomeStyle.Cards -> CardsHome(home, weekly, userName, prefs, now, actions)
    HomeStyle.Shelf -> ShelfHome(home, weekly, prefs, now, actions)
    HomeStyle.Page -> PageHome(home, words, weekly, userName, prefs, now, actions)
    HomeStyle.Day -> DayHome(home, prefs, now, actions)
    HomeStyle.Jukebox -> JukeboxHome(home, weekly, prefs, now, actions)
}

/** Changes the name [style] shows: the shelf's, the jukebox's, or else the user's own. An empty one goes back to the default. */
@Composable
internal fun HomeNameDialog(style: HomeStyle, userName: String, prefs: HomePrefs, settings: SettingsRepository, scope: CoroutineScope, onDismiss: () -> Unit) {
    if (style != HomeStyle.Shelf && style != HomeStyle.Jukebox) return NameEditDialog(userName, onDismiss)
    val shelf = style == HomeStyle.Shelf
    val current = if (shelf) prefs.shelfName else prefs.jukeboxName
    val default = stringResource(if (shelf) R.string.home_shelf_title else R.string.home_jukebox_title)
    TextInputDialog(
        title = stringResource(if (shelf) R.string.home_shelf_rename else R.string.home_jukebox_rename),
        label = stringResource(if (shelf) R.string.home_shelf_name else R.string.home_jukebox_name),
        confirmLabel = stringResource(R.string.save),
        onSubmit = { typed ->
            val name = if (typed == default) "" else typed
            scope.launch { if (shelf) settings.setHomeShelfName(name) else settings.setHomeJukeboxName(name) }
        },
        onDismiss = onDismiss,
        initial = current.ifBlank { default },
        allowBlank = true,
    )
}

/** Home without a single song, or before the first look at the library is done. */
@Composable
private fun NoMusic(actions: HomeActions, loaded: Boolean) {
    val library = koinInject<LibraryRepository>()
    val podcasts by library.podcasts.collectAsStateWithLifecycle(emptyList())
    Column(Modifier.fillMaxSize().windowInsetsPadding(SonoraInsets.top)) {
        Row(Modifier.fillMaxWidth().padding(end = 4.dp), Arrangement.End, Alignment.CenterVertically) { HomeIcons(actions) }
        if (loaded) EmptyState(
            Icons.Rounded.LibraryMusic, stringResource(R.string.songs_empty_title), Modifier.weight(1f),
            subtitle = stringResource(R.string.songs_empty_subtitle),
            action = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Button(actions.openLibrary) { Text(stringResource(R.string.home_open_library)) }
                    if (podcasts.isNotEmpty()) TextButton({ actions.navigate(Podcasts) }) { Text(stringResource(R.string.podcasts_title)) }
                }
            },
        )
    }
}

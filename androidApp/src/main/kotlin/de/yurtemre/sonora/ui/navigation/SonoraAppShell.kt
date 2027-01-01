package de.yurtemre.sonora.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.PlaybackErrorUi
import de.yurtemre.sonora.ui.components.LocalAudioPlaying
import de.yurtemre.sonora.ui.components.MiniPlayer
import de.yurtemre.sonora.ui.components.SonoraInsets
import de.yurtemre.sonora.ui.components.bottomSafePadding
import de.yurtemre.sonora.ui.components.padAndConsume
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.ShortNavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailItemDefaults
import androidx.compose.material3.windowsizeclass.WindowHeightSizeClass
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.clearAndSetSemantics
import de.yurtemre.sonora.ui.screens.nowplaying.NowPlayingTwoPane
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import de.yurtemre.sonora.ui.navigation.SonoraTransitions.pop
import de.yurtemre.sonora.ui.navigation.SonoraTransitions.predictivePop
import de.yurtemre.sonora.ui.navigation.SonoraTransitions.push
import de.yurtemre.sonora.ui.screens.album.AlbumRoute
import de.yurtemre.sonora.ui.screens.artist.ArtistRoute
import de.yurtemre.sonora.ui.screens.changelog.ChangelogRoute
import de.yurtemre.sonora.ui.screens.debug.DebugCachesRoute
import de.yurtemre.sonora.shared.devicesync.MixtapeSleeve
import de.yurtemre.sonora.ui.screens.devicesync.DeviceSyncRoute
import de.yurtemre.sonora.ui.screens.devicesync.MixtapeRequest
import de.yurtemre.sonora.ui.screens.jam.JamRoute
import de.yurtemre.sonora.ui.screens.jam.JamOwnPlaybackDialog
import de.yurtemre.sonora.ui.screens.jam.jamPlayerUi
import de.yurtemre.sonora.ui.screens.jam.miniPlayerControls
import de.yurtemre.sonora.jam.JamGuestActions
import de.yurtemre.sonora.ui.screens.jam.joinedOrNull
import de.yurtemre.sonora.jam.JamController
import de.yurtemre.sonora.shared.jam.JamSettings
import de.yurtemre.sonora.shared.jam.MAX_JAM_QUEUE
import androidx.compose.ui.platform.LocalResources
import de.yurtemre.sonora.ui.screens.favorites.FavoritesRoute
import de.yurtemre.sonora.ui.screens.folders.FolderBrowserRoute
import de.yurtemre.sonora.ui.screens.home.HomeRoute
import de.yurtemre.sonora.ui.screens.licenses.LicensesRoute
import de.yurtemre.sonora.ui.screens.playlist.PlaylistRoute
import de.yurtemre.sonora.ui.screens.recent.RecentlyPlayedRoute
import de.yurtemre.sonora.ui.screens.recent.RecommendedRoute
import de.yurtemre.sonora.ui.screens.recent.JumpBackRoute
import de.yurtemre.sonora.ui.screens.smartlist.SmartListRoute
import de.yurtemre.sonora.ui.screens.smartlist.SmartRuleListRoute
import de.yurtemre.sonora.ui.screens.weekly.WeeklyMixRoute
import de.yurtemre.sonora.ui.screens.settings.SettingsRoute
import de.yurtemre.sonora.ui.screens.settings.appearance.SettingsNowPlayingRoute
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsEqualizerRoute
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsHeadphonesRoute
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsTimersRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsNamesRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsLyricsRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsCleanupRoute
import de.yurtemre.sonora.ui.screens.settings.appearance.SettingsAppearanceRoute
import de.yurtemre.sonora.ui.screens.settings.appearance.SettingsHomeLayoutRoute
import de.yurtemre.sonora.ui.screens.settings.backup.SettingsBackupRoute
import de.yurtemre.sonora.ui.screens.settings.info.SettingsInfoRoute
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsPlaybackRoute
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsOutputProfilesRoute
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsSoundRoute
import de.yurtemre.sonora.ui.screens.settings.connect.SettingsConnectRoute
import de.yurtemre.sonora.ui.screens.settings.data.SettingsDataRoute
import de.yurtemre.sonora.ui.screens.settings.general.SettingsGeneralRoute
import de.yurtemre.sonora.ui.screens.settings.info.SettingsUpdatesRoute
import de.yurtemre.sonora.ui.screens.settings.online.SettingsOnlineRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsLibraryRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsFileAccessRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsTrashRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsAlbumLookupRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsAnalysisRoute
import de.yurtemre.sonora.ui.screens.settings.library.AlbumLookupReviewRoute
import de.yurtemre.sonora.ui.screens.settings.library.CueSuggestionsRoute
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsBatteryRoute
import de.yurtemre.sonora.ui.screens.settings.alarm.SettingsAlarmRoute
import de.yurtemre.sonora.ui.screens.settings.privacy.SettingsPrivacyRoute
import de.yurtemre.sonora.ui.screens.stats.DiaryRoute
import de.yurtemre.sonora.ui.screens.stats.StatsRoute
import de.yurtemre.sonora.shared.library.LedgerKind
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shortcuts.LaunchAction
import de.yurtemre.sonora.ui.screens.home.HomeSearchRequest
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import de.yurtemre.sonora.ui.screens.stats.LedgerRoute

/** Pops everything above the root `Library` entry (tab selection itself is state, not navigation; SPEC §6). */
private fun NavBackStack<NavKey>.popToLibrary() {
    while (size > 1) removeAt(lastIndex)
}

/**
 * The layout width of the shell. A large phone held sideways is as wide as a tablet (840 dp and up) but too low for the
 * two-pane layout: Now Playing had no room for its controls there, so it gets the phone layout with the slim rail.
 */
internal fun shellWidthClass(size: WindowSizeClass): WindowWidthSizeClass =
    if (size.widthSizeClass == WindowWidthSizeClass.Expanded && size.heightSizeClass == WindowHeightSizeClass.Compact) {
        WindowWidthSizeClass.Medium
    } else {
        size.widthSizeClass
    }

/**
 * App shell: adaptive navigation (DESIGN §6), Navigation 3 display (SPEC §6) and the Now Playing overlay slot.
 * Gate is hosted outside (MainActivity) and is not part of the back stack.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SonoraAppShell(
    windowSize: WindowSizeClass,
    defaultTab: LibraryTab,
    startOnHome: Boolean = false,
    onOpenNowPlaying: (() -> Unit)? = null,
    backStack: NavBackStack<NavKey> = rememberNavBackStack(Library),
    nowPlaying: NowPlayingSlotState = rememberNowPlayingSlotState(),
    /** The app shortcut to follow; [onLaunchActionDone] clears it. */
    launchAction: LaunchAction? = null,
    onLaunchActionDone: () -> Unit = {},
) {
    val widthSizeClass = shellWidthClass(windowSize)
    val controller = rememberNowPlayingController(nowPlaying)
    val openNowPlaying: () -> Unit = onOpenNowPlaying ?: controller::expand
    val playback: PlaybackConnection = koinInject()
    val player by playback.player.collectAsStateWithLifecycle()
    val sleepTimer by playback.sleepTimer.collectAsStateWithLifecycle()
    val jamController: JamController = koinInject()
    val jamState by jamController.state.collectAsStateWithLifecycle()
    val jamGuest = remember(jamController) { JamGuestActions(jamController) }
    // Cue points are ignored while a Jam runs (D-82); the playback service reads this flag.
    androidx.compose.runtime.LaunchedEffect(jamState) {
        de.yurtemre.sonora.playback.JamClipPolicy.jamActive = jamState !is de.yurtemre.sonora.jam.JamUiState.Idle
    }
    var showMiniSleep by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    if (showMiniSleep && jamPlayerUi(jamState).showSleepTimer) de.yurtemre.sonora.ui.screens.nowplaying.sheets.SleepTimerSheet(
        onDismiss = { showMiniSleep = false },
        connection = playback,
    )
    // Kept as a State (not delegated): only the mini player's progress line reads it, so position ticks
    // invalidate one draw call instead of recomposing the shell (P5-26).
    val position = playback.positionMs.collectAsStateWithLifecycle(0L)
    val flingPx = with(androidx.compose.ui.platform.LocalDensity.current) { 600.dp.toPx() }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val closedMsg = stringResource(R.string.miniplayer_closed)
    val undoLabel = stringResource(R.string.miniplayer_undo)
    val mini: @Composable () -> Unit = {
        if (player.currentSong != null && backStack.lastOrNull() != DrivingMode) MiniPlayer(
            state = player,
            progress = { if (player.durationMs > 0) position.value.toFloat() / player.durationMs else 0f },
            onOpen = openNowPlaying,
            expandProgress = { nowPlaying.fraction },
            onExpandDrag = nowPlaying::dragBy,
            onExpandDragStopped = { v -> nowPlaying.settle(v, flingPx) },
            sleepTimer = sleepTimer,
            onSleepTimerClick = { showMiniSleep = true },
            controls = miniPlayerControls(jamPlayerUi(jamState)),
            // A Jam guest's transport is a request to the host (and only when the host allows it).
            onTogglePlay = {
                val guest = jamState.joinedOrNull()
                when {
                    guest != null -> jamGuest.playPause(guest)
                    player.isCompleted -> { playback.seekTo(0); playback.play() }
                    else -> playback.togglePlayPause()
                }
            },
            onNext = { jamState.joinedOrNull()?.let(jamGuest::next) ?: playback.skipToNext() },
            onPrevious = { jamState.joinedOrNull()?.let(jamGuest::previous) ?: playback.skipToPrevious() },
            onClose = {
                nowPlaying.expanded = false
                playback.closePlayer()
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    if (snackbar.showSnackbar(closedMsg, undoLabel, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                        playback.undoClosePlayer()
                    }
                }
            },
        )
    }
    var rootTab by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(defaultTab) }
    var rootView by androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableStateOf(if (startOnHome) RootView.Home else RootView.Library)
    }
    val showNav = backStack.size == 1
    val onTab: (LibraryTab) -> Unit = {
        when {
            // From Home a nav item opens the Library on that tab; never a "reselect" (scroll to top).
            rootView == RootView.Home -> { backStack.popToLibrary(); rootTab = it; rootView = RootView.Library }
            it == rootTab && backStack.size == 1 -> de.yurtemre.sonora.ui.screens.home.HomeTabReselect.events.tryEmit(it)
            else -> { backStack.popToLibrary(); rootTab = it }
        }
    }
    val library: LibraryRepository = koinInject()
    androidx.compose.runtime.LaunchedEffect(launchAction) {
        if (launchAction == null) return@LaunchedEffect
        if (launchAction == LaunchAction.ShuffleAll) {
            library.songs.first().takeIf { it.isNotEmpty() }?.let { playback.playShuffled(it) }
        } else {
            nowPlaying.expanded = false
            backStack.popToLibrary()
        }
        when (launchAction) {
            LaunchAction.ShuffleAll -> Unit
            LaunchAction.Search -> { rootView = RootView.Home; HomeSearchRequest.send() }
            LaunchAction.Favorites -> backStack.open(Favorites)
            LaunchAction.DrivingMode -> backStack.open(DrivingMode)
        }
        onLaunchActionDone()
    }
    val navigate: (NavKey) -> Unit = { backStack.open(it) }
    val goBack: () -> Unit = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) }

    // Back rule 6: root tab ≠ default → switch to default; otherwise the activity finishes.
    // Home is stateless and symmetric: start view Home → Library goes to Home, Home exits; start view a tab →
    // Home goes to Library on the default tab, then rule 6.
    BackHandler(
        enabled = backStack.size == 1 && !nowPlaying.expanded &&
            (if (startOnHome) rootView == RootView.Library
            else rootView == RootView.Home || rootTab != defaultTab),
    ) {
        when {
            startOnHome -> rootView = RootView.Home
            rootView == RootView.Home -> { rootView = RootView.Library; rootTab = defaultTab }
            else -> rootTab = defaultTab
        }
    }

    val display: @Composable (Modifier, List<NavEntry<NavKey>>) -> Unit = { modifier, entries ->
        NavDisplay(
            entries = entries,
            modifier = modifier,
            onBack = goBack,
            transitionSpec = { push() },
            popTransitionSpec = { pop() },
            predictivePopTransitionSpec = { predictivePop() },
        )
    }

    val overlayMode = widthSizeClass != WindowWidthSizeClass.Expanded
    // Driving mode covers everything, Now Playing and a rail too. What was open before stays open behind it, so leaving
    // Driving mode leads back there (D-164).
    val drivingOnTop = backStack.lastOrNull() == DrivingMode
    val leaveDriving: () -> Unit = { if (backStack.lastOrNull() == DrivingMode) goBack() } // a second tap while it fades leaves nothing else
    val drivingShown = remember { MutableTransitionState(drivingOnTop) }.apply { targetState = drivingOnTop }
    val playerHidden = drivingOnTop && drivingShown.currentState
    val paneStack: List<NavKey> = if (drivingOnTop) backStack.dropLast(1) else backStack
    // One place for what the screens remember (scroll position, selection, typed text), above both layouts: one pane shows
    // these entries in a single NavDisplay, two panes split them over two. A store in each layout lost it at every switch.
    val entries = rememberDecoratedNavEntries(
        backStack = paneStack,
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
            remember { predictiveBackCorners() },
        ),
        entryProvider = entryProvider {
            entry<Library> { HomeRoute(rootTab, rootView, { rootView = it }, { rootTab = it }, navigate) }
            entry<Album> { AlbumRoute(it.name, it.artist, goBack, navigate) }
            entry<Artist> { ArtistRoute(it.name, goBack, onOpenAlbum = { n, a -> navigate(Album(n, a)) }, onNavigate = navigate) }
            entry<Playlist> { PlaylistRoute(it.id, goBack, onNavigate = navigate) }
            entry<Favorites> { FavoritesRoute(goBack, navigate) }
            entry<Folders> { FolderBrowserRoute(it.path, goBack, navigate) }
            entry<GenresAndDecades> { de.yurtemre.sonora.ui.screens.browse.GenreDecadeRoute(goBack, navigate) }
            entry<Podcasts> { de.yurtemre.sonora.ui.screens.podcasts.PodcastsRoute(goBack, navigate) }
            entry<RecentlyPlayed> { RecentlyPlayedRoute(goBack, navigate) }
            entry<Recommended> { RecommendedRoute(goBack, navigate) }
            entry<JumpBack> { JumpBackRoute(goBack, navigate) }
            entry<SmartList> { SmartListRoute(it.kind, goBack, navigate) }
            entry<SmartRuleList> { SmartRuleListRoute(it.id, goBack, navigate) }
            entry<WeeklyMix> { WeeklyMixRoute(goBack, navigate) }
            entry<Stats> { StatsRoute(goBack, navigate) }
            entry<Diary> { DiaryRoute(goBack) }
            entry<YearInReview> { de.yurtemre.sonora.ui.screens.stats.YearInReviewRoute(goBack) }
            entry<Ledger> { TextWidth { LedgerRoute(goBack, navigate) } }
            entry<LedgerDuplicates> { TextWidth { LedgerRoute(goBack, navigate, initialExpanded = LedgerKind.Duplicates.key) } }
            entry<Settings> { TextWidth { SettingsRoute(goBack, navigate) } }
            entry<SettingsAppearance> { TextWidth { SettingsAppearanceRoute(goBack) } }
            entry<SettingsNowPlaying> { TextWidth { SettingsNowPlayingRoute(goBack) } }
            entry<SettingsHomeLayout> { TextWidth { SettingsHomeLayoutRoute(goBack) } }
            entry<SettingsPlayback> { TextWidth { SettingsPlaybackRoute(goBack, navigate) } }
            entry<SettingsSound> { TextWidth { SettingsSoundRoute(goBack) } }
            entry<SettingsAnalysis> { TextWidth { SettingsAnalysisRoute(goBack) } }
            entry<SettingsEqualizer> { TextWidth { SettingsEqualizerRoute(goBack) } }
            entry<SettingsHeadphones> { TextWidth { SettingsHeadphonesRoute(goBack, navigate) } }
            entry<SettingsTimers> { TextWidth { SettingsTimersRoute(goBack, navigate) } }
            entry<SettingsOutputProfiles> { TextWidth { SettingsOutputProfilesRoute(goBack) } }
            entry<SettingsLibrary> { TextWidth { SettingsLibraryRoute(goBack) } }
            entry<SettingsNames> { TextWidth { SettingsNamesRoute(goBack) } }
            entry<SettingsLyrics> { TextWidth { SettingsLyricsRoute(goBack, navigate) } }
            entry<SettingsCleanup> { TextWidth { SettingsCleanupRoute(goBack, navigate) } }
            entry<SettingsTrash> { TextWidth { SettingsTrashRoute(goBack) } }
            entry<SettingsFileAccess> { TextWidth { SettingsFileAccessRoute(goBack) } }
            entry<SettingsAlbumLookup> { TextWidth { SettingsAlbumLookupRoute(goBack, navigate) } }
            entry<AlbumLookupReview> { TextWidth { AlbumLookupReviewRoute(goBack) } }
            entry<SettingsCueSuggestions> { TextWidth { CueSuggestionsRoute(goBack) } }
            entry<SettingsBattery> { TextWidth { SettingsBatteryRoute(goBack) } }
            entry<SettingsAlarm> { TextWidth { SettingsAlarmRoute(goBack) } }
            entry<SettingsGeneral> { TextWidth { SettingsGeneralRoute(goBack, navigate) } }
            entry<SettingsConnect> { TextWidth { SettingsConnectRoute(goBack, navigate) } }
            entry<SettingsData> { TextWidth { SettingsDataRoute(goBack, navigate) } }
            entry<SettingsOnline> { TextWidth { SettingsOnlineRoute(goBack, navigate) } }
            entry<SettingsUpdates> { TextWidth { SettingsUpdatesRoute(goBack, navigate) } }
            entry<SettingsPrivacy> { TextWidth { SettingsPrivacyRoute(goBack) } }
            entry<SettingsBackup> { TextWidth { SettingsBackupRoute(goBack) } }
            entry<SettingsDeviceSync> { TextWidth { DeviceSyncRoute(goBack) } }
            entry<DeviceSyncMixtape> { k ->
                TextWidth {
                    DeviceSyncRoute(goBack, MixtapeRequest(k.playlistId, MixtapeSleeve(k.title, k.note, k.from)))
                }
            }
            entry<SettingsInfo> { TextWidth { SettingsInfoRoute(goBack, navigate) } }
            entry<Jam> { key ->
                TextWidth {
                    JamRoute(
                        join = key.join,
                        host = if (key.host) JamSettings(key.guestsCanAdd, key.guestsCanControl, key.allowGuestFetch, key.songEffects) else null,
                        onBack = goBack,
                        onOpenPlayer = { if (player.currentSong != null) controller.expand() },
                    )
                }
            }
            entry<Changelog> { TextWidth { ChangelogRoute(goBack) } }
            entry<Licenses> { TextWidth { LicensesRoute(goBack) } }
            entry<Diagnostics> { de.yurtemre.sonora.ui.screens.diagnostics.DiagnosticsRoute(goBack) }
            entry<DebugCaches> { DebugCachesRoute(goBack) }
        },
    )
    // Expanded widths: the detail pane shows only backStack.drop(1); with a single detail entry NavDisplay has nothing
    // to pop, so the shell closes the detail pane (detail first, then the list). Registered before the panes so any
    // screen handler inside the detail (selection, search) still wins.
    BackHandler(enabled = !overlayMode && backStack.size == 2 && !nowPlaying.expanded) { goBack() }
    val openOnlineSettings: () -> Unit = remember(nowPlaying, backStack) {
        {
            nowPlaying.expanded = false
            backStack.open(SettingsOnline)
        }
    }
    CompositionLocalProvider(
        LocalNowPlayingController provides controller,
        LocalOpenOnlineSettings provides openOnlineSettings,
    ) { Box(Modifier.fillMaxSize()) {
        // While the overlay covers the shell, TalkBack must not reach the content behind it (P6-03).
        StillWhile({ drivingOnTop || overlayMode && nowPlaying.covers }) { Box(Modifier.fillMaxSize().then(if (drivingOnTop || overlayMode && nowPlaying.expanded) Modifier.clearAndSetSemantics {} else Modifier)) {
        // One place for the phone layouts, upright and sideways: what a screen remembers (scroll position, typed text, an
        // open dialog) is stored under its place in the layout, so with a layout each, turning the phone lost all of it.
        if (overlayMode) {
            val sideways = widthSizeClass == WindowWidthSizeClass.Medium
            val hasMini = player.currentSong != null
            Row(Modifier.fillMaxSize()) {
                if (sideways) NavigationRail(
                    modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)),
                    windowInsets = WindowInsets(0),
                ) {
                    LibraryTab.entries.forEach { tab ->
                        NavigationRailItem(
                            colors = NavigationRailItemDefaults.colors(selectedTextColor = MaterialTheme.colorScheme.onSurface),
                            selected = rootView == RootView.Library && rootTab == tab,
                            onClick = { onTab(tab) },
                            icon = { Icon(tab.icon, null) },
                            label = { Text(stringResource(tab.labelRes)) },
                        )
                    }
                }
                Scaffold(
                    modifier = Modifier.weight(1f)
                        .then(if (sideways) Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start)) else Modifier),
                    snackbarHost = { if (!sideways && !nowPlaying.expanded && !drivingOnTop) SnackbarHost(snackbar) },
                    bottomBar = {
                        if (sideways) {
                            if (hasMini) Box(Modifier.windowInsetsPadding(railContentBottom())) { mini() }
                        } else {
                            // Home is a full-screen dashboard: the bar only shows with the Library (and animates in/out with the swap).
                            val barVisible = showNav && rootView == RootView.Library
                            // The keyboard on Home belongs to the search on top of it, which makes its own room. Moving the bar
                            // with it made Home shorter, and its buttons jumped to where a short screen has them. The pages
                            // further in have no room of their own for it.
                            val clearance = when {
                                barVisible -> Modifier
                                showNav -> Modifier.windowInsetsPadding(SonoraInsets.bottomBehindKeyboard)
                                else -> Modifier.bottomSafePadding()
                            }
                            Column(clearance) {
                                mini()
                                androidx.compose.animation.AnimatedVisibility(
                                    barVisible,
                                    enter = androidx.compose.animation.expandVertically(),
                                    exit = androidx.compose.animation.shrinkVertically(),
                                ) { ShortNavigationBar {
                                    LibraryTab.entries.forEach { tab ->
                                        ShortNavigationBarItem(
                                            colors = ShortNavigationBarItemDefaults.colors().let { it.copy(it.selectedIconColor, MaterialTheme.colorScheme.onSurface) },
                                            selected = rootView == RootView.Library && rootTab == tab,
                                            onClick = { onTab(tab) },
                                            icon = { Icon(tab.icon, null) },
                                            label = { Text(stringResource(tab.labelRes)) },
                                        )
                                    }
                                } }
                            }
                        }
                    },
                ) { padding ->
                    // Sideways without a mini player there is no bar, and the screens pad for the system bar themselves.
                    val bottom = if (sideways && !hasMini) 0.dp else padding.calculateBottomPadding()
                    display(Modifier.fillMaxSize().padAndConsume(PaddingValues(bottom = bottom)), entries)
                }
            }
        } else Row(Modifier.fillMaxSize()) {
            WideNavigationRail(
                state = androidx.compose.material3.rememberWideNavigationRailState(androidx.compose.material3.WideNavigationRailValue.Expanded),
                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)),
                windowInsets = WindowInsets(0),
            ) {
                LibraryTab.entries.forEach { tab ->
                    WideNavigationRailItem(
                        colors = WideNavigationRailItemDefaults.colors().let { it.copy(it.selectedIconColor, MaterialTheme.colorScheme.onSurface) },
                        selected = rootView == RootView.Library && rootTab == tab,
                        onClick = { onTab(tab) },
                        icon = { Icon(tab.icon, null) },
                        label = { Text(stringResource(tab.labelRes)) },
                        railExpanded = true,
                    )
                }
            }
            val showNowPlayingPane = nowPlaying.expanded && player.currentSong != null
            val hasDetail = entries.size > 1
            ListDetail(
                list = { m -> RailContent(hasMini = player.currentSong != null && !nowPlaying.expanded, display = { display(it, entries.take(1)) }, mini = mini, modifier = m) },
                detail = if (showNowPlayingPane || hasDetail) {
                    { m ->
                        // Keep the detail NavDisplay mounted behind NowPlayingTwoPane so opening/closing
                        // Now Playing preserves detail saveable state and ViewModels.
                        Box(m) {
                            if (hasDetail) {
                                display(
                                    Modifier.fillMaxSize().then(if (showNowPlayingPane) Modifier.clearAndSetSemantics {} else Modifier),
                                    entries.drop(1),
                                )
                            }
                            if (showNowPlayingPane) {
                                // Consume pointer events so taps and scrolls cannot leak through to the obscured detail pane.
                                Box(
                                    Modifier.fillMaxSize().pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                awaitPointerEvent().changes.forEach { it.consume() }
                                            }
                                        }
                                    },
                                )
                                NowPlayingTwoPane(
                                    onCollapse = { nowPlaying.expanded = false },
                                    onOpenAlbum = { nowPlaying.expanded = false; navigate(albumKeyOf(it)) },
                                    onOpenArtist = { nowPlaying.expanded = false; navigate(artistKeyOf(it)) },
                                    snackbarHostState = snackbar,
                                    onJam = { if (it != DrivingMode) nowPlaying.expanded = false; navigate(it) },
                                    hidden = playerHidden,
                                    modifier = Modifier.fillMaxSize()
                                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End)),
                                )
                            }
                        }
                    }
                } else null,
                spineDivider = showNowPlayingPane,
            )
        }
        } }
        if (overlayMode) NowPlayingSlot(nowPlaying, snackbarHostState = snackbar, onNavigate = navigate, hidden = playerHidden)
        // Expanded widths show Now Playing as a pane; back collapses it there. Composed (registered) only while
        // expanded and after the panes, so it is the topmost callback and beats the list's handlers.
        if (!overlayMode && nowPlaying.expanded) BackHandler { nowPlaying.expanded = false }
        // After Now Playing, so it is drawn above it and its back handler wins.
        if (drivingOnTop) BackHandler { leaveDriving() }
        AnimatedVisibility(drivingShown, enter = fadeIn(), exit = fadeOut()) {
            de.yurtemre.sonora.ui.screens.driving.DrivingModeRoute(onExit = leaveDriving)
        }
        if (widthSizeClass != WindowWidthSizeClass.Compact || nowPlaying.expanded || drivingOnTop) {
            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).bottomSafePadding()
                    .padding(bottom = if (!nowPlaying.expanded && player.currentSong != null) 72.dp else 0.dp),
            )
        }
        // Automatic launch update check + update sheet (UPD-05); placed once.
        de.yurtemre.sonora.update.UpdatePromptHost()
        // What a Jam that just ended looked like (who joined, songs played): local only, dismissable.
        de.yurtemre.sonora.ui.screens.jam.JamRecapHost()
        // A Jam guest's own playback asks first: leave the Jam, add to the Jam queue, or stay.
        val res = LocalResources.current
        val errors by rememberUpdatedState(res)
        androidx.compose.runtime.LaunchedEffect(playback) {
            playback.playbackErrors.collectLatest { error ->
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(playbackErrorText(errors, error), duration = SnackbarDuration.Short)
            }
        }
        JamOwnPlaybackDialog(onSentToJam = { sent ->
            val message = if (sent > 0) res.getQuantityString(R.plurals.jam_sent_songs_to_jam, sent, sent)
            else res.getString(R.string.jam_queue_full, MAX_JAM_QUEUE)
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(message, duration = SnackbarDuration.Short)
            }
        })
    } }
}


/** [content] without its endless animations while it is [covered]: nobody sees them, but each of their frames costs power. */
@Composable
private fun StillWhile(covered: () -> Boolean, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalAudioPlaying provides (LocalAudioPlaying.current && !covered()), content = content)

/** What the mini player beside a rail keeps clear of. */
@Composable
private fun railContentBottom() = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.End)

/**
 * Content column beside a navigation rail. The rail already pads the start side; the mini player keeps clear of the
 * navigation bar itself and, when shown, consumes the bottom inset so screens above it don't pad for it twice.
 */
@Composable
private fun RailContent(hasMini: Boolean, display: @Composable (Modifier) -> Unit, mini: @Composable () -> Unit, modifier: Modifier) {
    Column(modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))) {
        display(Modifier.weight(1f).then(if (hasMini) Modifier.consumeWindowInsets(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)) else Modifier))
        if (hasMini) Box(Modifier.windowInsetsPadding(railContentBottom())) { mini() }
    }
}

private fun playbackErrorText(res: android.content.res.Resources, error: PlaybackErrorUi): String {
    val title = error.title ?: res.getString(R.string.playback_error_unknown_song)
    return when {
        !error.stopped -> res.getString(R.string.playback_error_skipped, title)
        error.several -> res.getString(R.string.playback_error_stopped_several)
        else -> res.getString(R.string.playback_error_stopped, title)
    }
}

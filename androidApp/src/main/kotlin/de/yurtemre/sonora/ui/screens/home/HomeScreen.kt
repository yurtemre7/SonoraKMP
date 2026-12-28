package de.yurtemre.sonora.ui.screens.home

import kotlinx.coroutines.flow.receiveAsFlow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Velocity
import de.yurtemre.sonora.ui.navigation.LibraryTab

/** Slot for a tab's body; P5-04 plugs the real tabs in. */
/** Emits a tab when its nav item is selected again (scroll to top). */
object HomeTabReselect {
    val events = kotlinx.coroutines.flow.MutableSharedFlow<LibraryTab>(extraBufferCapacity = 1)
}

/** Opens the Home search from outside (app shortcut); waits for Home when it is not on screen yet. */
object HomeSearchRequest {
    private val requests = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    val events = requests.receiveAsFlow()
    fun send() { requests.trySend(Unit) }
}

typealias HomeTabContent = @Composable (LibraryTab, HomeTabState) -> Unit

/** Home scaffold (DESIGN §6b): header with in-place search, per-tab sort sheet, [tabContent] body. */
@Composable
fun HomeScreen(
    tab: LibraryTab,
    header: HomeHeaderState,
    state: HomeTabState,
    query: String,
    onQueryChange: (String) -> Unit,
    onSortSelect: (String) -> Unit,
    onSortDirection: (Boolean) -> Unit,
    onRecentlyPlayed: () -> Unit,
    onFavorites: () -> Unit,
    onFolders: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onShuffle: () -> Unit = {},
    onPullToHome: () -> Unit = {},
    onGenresAndDecades: () -> Unit = {},
    onPodcasts: () -> Unit = {},
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    tabContent: HomeTabContent = { t, s -> PlaceholderTabContent(t, s) },
) {
    var sortOpen by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(query.isNotEmpty()) }
    val haptics = LocalHapticFeedback.current
    val threshold = with(LocalDensity.current) { 72.dp.toPx() }
    val currentPullToHome by androidx.compose.runtime.rememberUpdatedState(onPullToHome)
    val pull = remember(threshold) {
        PullToHome(threshold) {
            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
            currentPullToHome()
        }
    }
    // One-time hint (per install, kept in app-private prefs) about the pull-down-to-Home gesture.
    val context = androidx.compose.ui.platform.LocalContext.current
    val hintText = androidx.compose.ui.res.stringResource(de.yurtemre.sonora.R.string.home_hint_pull_down)
    val hintAction = androidx.compose.ui.res.stringResource(de.yurtemre.sonora.R.string.home_hint_got_it)
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val prefs = runCatching { context.getSharedPreferences("home_hints", android.content.Context.MODE_PRIVATE) }.getOrNull()
        if (prefs != null && !prefs.getBoolean("pull_to_home_seen", false)) {
            prefs.edit().putBoolean("pull_to_home_seen", true).apply()
            snackbarHostState.showSnackbar(hintText, hintAction, withDismissAction = true, duration = androidx.compose.material3.SnackbarDuration.Long)
        }
    }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            HomeHeader(
                tab = tab, state = state, isSyncing = header.isSyncing,
                searchOpen = searchOpen, query = query, onQueryChange = onQueryChange,
                onOpenSearch = { searchOpen = true },
                onCloseSearch = { onQueryChange(""); searchOpen = false },
                onSortClick = { sortOpen = true },
                onShuffle = onShuffle,
                onRecentlyPlayed = onRecentlyPlayed, onFavorites = onFavorites, onFolders = onFolders, onGenresAndDecades = onGenresAndDecades, onSettings = onSettings, onHome = onPullToHome, onPodcasts = onPodcasts,
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())
                .windowInsetsPadding(de.yurtemre.sonora.ui.components.SonoraInsets.horizontal).imePadding().nestedScroll(pull),
        ) {
            TabContentSwitcher(tab) { tabContent(tab, state) }
        }
    }
    if (sortOpen) SortSheet(tab, state.sort, onSortSelect, onSortDirection, onDismiss = { sortOpen = false })
}

/** Dragging down at the top of the list by [thresholdPx] (cumulative, direct touch only) returns to Home, once per gesture. */
private class PullToHome(private val thresholdPx: Float, private val onTrigger: () -> Unit) : NestedScrollConnection {
    private var pulled = 0f
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && available.y > 0f && consumed.y == 0f) {
            if (pulled.isFinite()) {
                pulled += available.y
                if (pulled > thresholdPx) { pulled = Float.NEGATIVE_INFINITY; onTrigger() }
            }
        } else if (source == NestedScrollSource.UserInput && (available.y < 0f || consumed.y != 0f)) {
            if (pulled.isFinite()) pulled = 0f
        }
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity { pulled = 0f; return Velocity.Zero }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity { pulled = 0f; return Velocity.Zero }
}

/** Plain list until the real tab composables land. */
@Composable
fun PlaceholderTabContent(tab: LibraryTab, state: HomeTabState) {
    val labels: List<Pair<Any, String>> = when (tab) {
        LibraryTab.Songs -> state.songs.map { it.id to it.title }
        LibraryTab.Albums -> state.albums.map { it.key() to it.name }
        LibraryTab.Artists -> state.artists.map { it.key() to it.name }
        LibraryTab.Playlists -> state.playlists.map { it.id to it.name }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(labels, key = { it.first }) { (_, label) ->
            Text(label, style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp))
        }
    }
}

/**
 * Swaps only the tab body (the header above stays put) with a quick fade-in of the incoming tab, instant with reduce
 * motion. Each tab keeps its own saveable state (scroll position, dialogs) in a SaveableStateHolder.
 */
@Composable
private fun TabContentSwitcher(tab: LibraryTab, content: @Composable () -> Unit) {
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val reduceMotion = de.yurtemre.sonora.ui.theme.LocalReduceMotion.current
    // The fade starts from 0 in the same composition that shows the new tab. It used to be set to 0 from a
    // LaunchedEffect, i.e. one frame late: the new tab flashed at full alpha, vanished, then faded in.
    val seen = remember { object { var composed = false } }
    val alpha = remember(tab) { androidx.compose.animation.core.Animatable(if (!seen.composed || reduceMotion) 1f else 0f) }
    androidx.compose.runtime.SideEffect { seen.composed = true }
    androidx.compose.runtime.LaunchedEffect(tab) {
        if (alpha.value < 1f) alpha.animateTo(1f, androidx.compose.animation.core.tween(160))
    }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }) {
        holder.SaveableStateProvider(tab.name) { content() }
    }
}

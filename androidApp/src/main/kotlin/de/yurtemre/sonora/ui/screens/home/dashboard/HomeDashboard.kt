package de.yurtemre.sonora.ui.screens.home.dashboard

import de.yurtemre.sonora.ui.components.displayArtist
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.graphicsLayer
import de.yurtemre.sonora.shared.model.HomeSectionState
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ReorderableCollectionItemScope
import sh.calvin.reorderable.ReorderableLazyListState
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.library.DustOff
import de.yurtemre.sonora.shared.library.WeeklyMixRepository
import de.yurtemre.sonora.shared.model.HomeSection
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.FavoritesRepository
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.components.AlbumArt
import de.yurtemre.sonora.ui.components.DevBadge
import de.yurtemre.sonora.ui.components.SonoraInsets
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.navigation.Album
import de.yurtemre.sonora.ui.navigation.Favorites
import de.yurtemre.sonora.ui.navigation.JumpBack
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.navigation.RecentlyPlayed
import de.yurtemre.sonora.ui.navigation.Recommended
import de.yurtemre.sonora.ui.navigation.Settings
import de.yurtemre.sonora.ui.navigation.Stats
import de.yurtemre.sonora.ui.navigation.WeeklyMix
import de.yurtemre.sonora.ui.screens.home.NameEditDialog
import de.yurtemre.sonora.ui.screens.home.greetingRes
import de.yurtemre.sonora.ui.screens.home.tabs.WeeklyMixCard
import de.yurtemre.sonora.ui.screens.settings.appearance.labelRes
import de.yurtemre.sonora.ui.screens.weekly.WeeklyMixViewModel
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import de.yurtemre.sonora.ui.theme.SleeveShape
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * The Home dashboard: app-name toolbar + greeting, then the sections of [HomeSection] (Jump back in, stats glance,
 * favourite song, library tiles, Favorites, Recommended, mixes, Dust off) in the user's order, plus a Shuffle all
 * floating action button when idle on Home. Swiping up past the end opens the Library.
 */
@Composable
fun HomeDashboard(
    userName: String,
    isHomeActive: Boolean,
    onOpenTab: (LibraryTab) -> Unit,
    onOpenLibrary: () -> Unit,
    onNavigate: (NavKey) -> Unit,
    modifier: Modifier = Modifier,
) {
    val library = koinInject<LibraryRepository>()
    val stats = koinInject<StatsRepository>()
    val clock = koinInject<Clock>()
    val weeklyRepo = koinInject<WeeklyMixRepository>()
    val playback = koinInject<PlaybackConnection>()
    val playlistRepo = koinInject<PlaylistRepository>()
    val favoritesRepo = koinInject<FavoritesRepository>()
    val vm = viewModel { HomeDashboardViewModel(library, stats, clock, playlistRepo, favoritesRepo) }
    val player by playback.player.collectAsStateWithLifecycle()
    val favoriteSongs by vm.favoriteSongs.collectAsStateWithLifecycle()
    val searchQuery by vm.query.collectAsStateWithLifecycle()
    val searchResults by vm.searchResults.collectAsStateWithLifecycle()
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(searchOpen) { vm.setSearchActive(searchOpen) }
    val settingsRepo = koinInject<SettingsRepository>()
    val stored by remember(settingsRepo) { settingsRepo.settings.map { it.homeLayout }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(null)
    // A local copy so a long-press drag is smooth; it follows the stored layout otherwise and is saved when the drag ends.
    var layout by remember { mutableStateOf<List<HomeSectionState>?>(null) }
    var dragging by remember { mutableStateOf(false) }
    // Reorder mode: sections show a drag handle (and TalkBack Move up/down actions) so tiles keep their own long-press.
    var editing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(stored) { if (!dragging) layout = stored }
    val recommended by vm.recommended.collectAsStateWithLifecycle()
    val glance by vm.glance.collectAsStateWithLifecycle()
    val timeMix by vm.timeMix.collectAsStateWithLifecycle()
    val jumpBack by vm.jumpBack.collectAsStateWithLifecycle()
    val dustOff by vm.dustOff.collectAsStateWithLifecycle()
    val hasPlaylistSongs by vm.hasPlayablePlaylist.collectAsStateWithLifecycle()
    val weeklyVm = viewModel { WeeklyMixViewModel(weeklyRepo, library.songs.map { it.isNotEmpty() }, clock) }
    val weekly by weeklyVm.ui.collectAsStateWithLifecycle()
    LifecycleResumeEffect(weeklyVm) { weeklyVm.onResume(); onPauseOrDispose { } }
    val scope = rememberCoroutineScope()
    var nameDialog by rememberSaveable { mutableStateOf(false) }

    val upLabel = stringResource(R.string.home_layout_move_up)
    val downLabel = stringResource(R.string.home_layout_move_down)
    val handleLabel = stringResource(R.string.home_layout_drag_handle)
    val haptics = LocalHapticFeedback.current
    val reduceMotion = LocalReduceMotion.current
    val threshold = with(LocalDensity.current) { 72.dp.toPx() }
    val swipeUp = remember(threshold, onOpenLibrary) {
        SwipeUpToLibrary(threshold) {
            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
            onOpenLibrary()
        }
    }

    val pullDown = remember(threshold) {
        PullDownToSearch(threshold) {
            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
            searchOpen = true
        }
    }

    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        // Only sections move; the header and the end spacer are not reorderable. Hidden or empty sections add no
        // item, so the move is mapped by key onto the full layout.
        val moving = HomeSection.entries.firstOrNull { it.key == from.key } ?: return@rememberReorderableLazyListState
        val target = HomeSection.entries.firstOrNull { it.key == to.key } ?: return@rememberReorderableLazyListState
        val current = layout ?: return@rememberReorderableLazyListState
        val fromIndex = current.indexOfFirst { it.section == moving }
        val toIndex = current.indexOfFirst { it.section == target }
        if (fromIndex < 0 || toIndex < 0) return@rememberReorderableLazyListState
        dragging = true
        layout = current.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }
    LaunchedEffect(reorderState.isAnyItemDragging) {
        if (reorderState.isAnyItemDragging) {
            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        } else if (dragging) {
            dragging = false
            layout?.let { settingsRepo.setHomeLayout(it) }
        }
    }

    val hasSongs = (glance?.songCount ?: 0) > 0
    val hasPlayback = player.currentSong != null || player.isPlaying
    val showShuffleFab = isHomeActive && hasSongs && !hasPlayback && !searchOpen && !editing
    val fabExpanded by remember {
        derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 60 }
    }

    Box(modifier.fillMaxSize().windowInsetsPadding(SonoraInsets.horizontal)) {
    Box(Modifier.fillMaxSize().nestedScroll(swipeUp).nestedScroll(pullDown)) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "header") {
                DashboardHeader(
                    userName = userName,
                    onEditName = { nameDialog = true },
                    onSettings = { onNavigate(Settings) },
                    onSearch = { searchOpen = true },
                    editing = editing,
                    onToggleEditing = { editing = !editing },
                    modifier = Modifier.windowInsetsPadding(SonoraInsets.top),
                )
            }
            // Sections follow the order and visibility from Settings > Appearance > Home layout; a section whose data
            // is empty adds no item, so the rest closes up. Until the stored layout arrives only the header shows.
            // Whether each section currently adds an item; Move up/down hop over the ones that do not.
            fun present(section: HomeSection): Boolean = when (section) {
                HomeSection.JumpBack -> jumpBack.isNotEmpty()
                HomeSection.Tiles -> true
                HomeSection.Glance -> glance != null
                HomeSection.Favorite -> glance?.favorite != null
                HomeSection.Favorites -> favoriteSongs.isNotEmpty()
                HomeSection.Recommended -> recommended.isNotEmpty() || hasSongs
                HomeSection.TimeMix -> timeMix?.songs?.isNotEmpty() == true
                HomeSection.Weekly -> weekly.loaded && weekly.songs.isNotEmpty()
                HomeSection.DustOff -> dustOff.isNotEmpty()
            }
            val shown = layout.orEmpty().filter { it.visible && present(it.section) }.map { it.section }
            fun move(section: HomeSection, delta: Int) {
                val neighbour = shown.getOrNull(shown.indexOf(section) + delta) ?: return
                val next = layout?.moveSectionTo(section, neighbour) ?: return
                layout = next
                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                scope.launch { settingsRepo.setHomeLayout(next) }
            }
            fun sectionItem(section: HomeSection, content: @Composable () -> Unit) {
                val index = shown.indexOf(section)
                draggableSection(
                    reorderState, section, editing,
                    handleLabel = handleLabel, upLabel = upLabel, downLabel = downLabel,
                    moveUp = if (index > 0) ({ move(section, -1) }) else null,
                    moveDown = if (index in 0 until shown.lastIndex) ({ move(section, 1) }) else null,
                    content = content,
                )
            }
            shown.forEach { section ->
                when (section) {
                    HomeSection.JumpBack -> if (jumpBack.isNotEmpty()) sectionItem(section) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            LinkedSectionHeader(stringResource(R.string.home_jump_back_in), onClick = { onNavigate(JumpBack) })
                            JumpBackInRow(
                                jumpBack,
                                onOpen = { onNavigate(Album(it.albumName, it.albumArtist)) },
                                onPlay = { if (it.songs.isNotEmpty()) playback.playSong(it.songs.first(), it.songs) },
                                onSeeAll = { onNavigate(JumpBack) },
                            )
                        }
                    }
                    HomeSection.Glance -> glance?.let { g ->
                        sectionItem(section) { StatsGlanceCard(g, onOpenStats = { onNavigate(Stats) }) }
                    }
                    HomeSection.Favorite -> glance?.let { g ->
                        g.favorite?.let { fav ->
                            sectionItem(section) {
                                FavoriteSongCard(
                                    song = fav,
                                    plays = g.favoritePlays,
                                    onPlay = { playback.playSong(fav, listOf(fav)) },
                                )
                            }
                        }
                    }
                    HomeSection.Tiles -> sectionItem(section) {
                        HomeTiles(
                            onOpenTab,
                            quickEnabled = { tab -> if (tab == LibraryTab.Playlists) hasPlaylistSongs else hasSongs },
                            onQuickShuffle = { tab ->
                                scope.launch { vm.randomTarget(tab)?.let { playback.playShuffled(it.songs, it.playlistId) } }
                            },
                        )
                    }
                    HomeSection.Favorites -> if (favoriteSongs.isNotEmpty()) sectionItem(section) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            LinkedSectionHeader(stringResource(R.string.home_action_favorites), onClick = { onNavigate(Favorites) })
                            SongCarousel(favoriteSongs, playback, onSeeAll = { onNavigate(Favorites) })
                        }
                    }
                    // Rows with no data: a short message once the library has songs; nothing at all on a fresh install
                    // or while the first stats emission is pending.
                    HomeSection.Recommended -> if (recommended.isNotEmpty() || hasSongs) sectionItem(section) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            LinkedSectionHeader(stringResource(R.string.home_recommended), onClick = { onNavigate(Recommended) })
                            if (recommended.isNotEmpty()) SongCarousel(recommended, playback, onSeeAll = { onNavigate(Recommended) })
                            else EmptyRowMessage(stringResource(R.string.home_recommended_empty))
                        }
                    }
                    HomeSection.TimeMix -> timeMix?.takeIf { it.songs.isNotEmpty() }?.let { mix ->
                        sectionItem(section) { TimeMixCard(mix, onPlay = { playback.playSong(mix.songs.first(), mix.songs) }) }
                    }
                    HomeSection.Weekly -> if (weekly.loaded && weekly.songs.isNotEmpty()) sectionItem(section) {
                        WeeklyMixCard(weekly, onOpen = { onNavigate(WeeklyMix) }, modifier = Modifier)
                    }
                    HomeSection.DustOff -> if (dustOff.isNotEmpty()) sectionItem(section) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            PlainSectionHeader(stringResource(R.string.home_dust_off), stringResource(R.string.home_dust_off_subtitle))
                            SongCarousel(dustOff, playback, onSeeAll = null, limit = DustOff.DEFAULT_LIMIT)
                        }
                    }
                }
            }
            item(key = "end") { Spacer(Modifier.height(if (showShuffleFab) 88.dp else 16.dp)) }
        }
    }
    val shuffleDesc = stringResource(R.string.home_card_shuffle_all_cd)
    AnimatedVisibility(
        visible = showShuffleFab,
        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        enter = if (reduceMotion) EnterTransition.None else scaleIn(
            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
            initialScale = 0.8f,
        ) + fadeIn(tween(180)) + slideInVertically(
            animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium),
        ) { it / 3 },
        exit = if (reduceMotion) ExitTransition.None else scaleOut(
            animationSpec = tween(150),
            targetScale = 0.8f,
        ) + fadeOut(tween(120)) + slideOutVertically(tween(150)) { it / 3 },
        label = "shuffleFab",
    ) {
        ExtendedFloatingActionButton(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                scope.launch { playback.playShuffled(library.songs.first()) }
            },
            expanded = fabExpanded,
            icon = { Icon(Icons.Rounded.Shuffle, contentDescription = null) },
            text = { Text(stringResource(R.string.home_card_shuffle_all)) },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.semantics { contentDescription = shuffleDesc },
        )
    }
    // Outside the nested-scroll box above so scrolling the results never triggers the swipe up or pull down shortcuts.
    AnimatedVisibility(searchOpen, enter = fadeIn() + slideInVertically { -it / 8 }, exit = fadeOut() + slideOutVertically { -it / 8 }) {
        HomeSearchPanel(
            query = searchQuery,
            results = searchResults,
            playback = playback,
            onQueryChange = vm::setQuery,
            onClose = { searchOpen = false; vm.setQuery("") },
        )
    }
    }
    if (nameDialog) NameEditDialog(userName, onDismiss = { nameDialog = false })
}

/**
 * A Home section as one lazy item. In reorder mode a handle row above it starts the drag (so tiles inside keep their own
 * long-press) and the section exposes TalkBack "Move up/down" actions that reorder through the same layout state.
 */
private fun LazyListScope.draggableSection(
    state: ReorderableLazyListState,
    section: HomeSection,
    editing: Boolean,
    handleLabel: String,
    upLabel: String,
    downLabel: String,
    moveUp: (() -> Unit)?,
    moveDown: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    item(key = section.key) {
        ReorderableItem(state, key = section.key) { isDragging ->
            val scale by animateFloatAsState(if (isDragging) 1.03f else 1f, label = "sectionDrag")
            Column(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
                if (editing) SectionHandleRow(stringResource(section.labelRes), handleLabel, upLabel, downLabel, moveUp, moveDown)
                content()
            }
        }
    }
}

@Composable
private fun ReorderableCollectionItemScope.SectionHandleRow(
    sectionLabel: String,
    handleLabel: String,
    upLabel: String,
    downLabel: String,
    moveUp: (() -> Unit)?,
    moveDown: (() -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .semantics(mergeDescendants = true) {
                customActions = buildList {
                    if (moveUp != null) add(CustomAccessibilityAction(upLabel) { moveUp(); true })
                    if (moveDown != null) add(CustomAccessibilityAction(downLabel) { moveDown(); true })
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            sectionLabel,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = {}, modifier = Modifier.draggableHandle().size(48.dp)) {
            Icon(Icons.Filled.DragHandle, contentDescription = handleLabel)
        }
    }
}

private const val HOME_ROW_SONGS = 3
private const val NAME_MARK = "\uE000"

@Composable
private fun DashboardHeader(
    userName: String,
    onEditName: () -> Unit,
    onSettings: () -> Unit,
    onSearch: () -> Unit,
    editing: Boolean,
    onToggleEditing: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            // The title group takes all the free width so the gear stays at the end (a fill = false weight plus a
            // second weighted Spacer left the title's unused share as a gap in front of the gear).
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = (-0.6).sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                )
                Spacer(Modifier.width(8.dp))
                DevBadge()
            }
            IconButton(onClick = onToggleEditing) {
                if (editing) Icon(Icons.Rounded.Check, stringResource(R.string.home_reorder_done))
                else Icon(Icons.Rounded.Edit, stringResource(R.string.home_reorder_start))
            }
            IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, stringResource(R.string.home_action_settings)) }
        }
        // The greeting places the name differently per language: format with a marker, split around it and link the name.
        val greeting = stringResource(greetingRes(), NAME_MARK)
        val linkStyle = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))
        val text = remember(greeting, userName, linkStyle) {
            val at = greeting.indexOf(NAME_MARK)
            buildAnnotatedString {
                if (at < 0) append(greeting)
                else {
                    append(greeting.substring(0, at))
                    withLink(LinkAnnotation.Clickable("name", linkStyle) { onEditName() }) { append(userName) }
                    append(greeting.substring(at + NAME_MARK.length))
                }
            }
        }
        Text(
            text,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Light),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        )
        SearchCta(onSearch, Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun EmptyRowMessage(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    )
}

/** Three song cards, then a See all card; tapping a song plays it with the whole list as the queue. */
@Composable
private fun SongCarousel(songs: List<Song>, playback: PlaybackConnection, onSeeAll: (() -> Unit)?, limit: Int = HOME_ROW_SONGS) {
    LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(songs.take(limit), key = { it.id }) { song -> SongCard(song) { playback.playSong(song, songs) } }
        if (onSeeAll != null) item(key = "see_all") { SeeAllCard(onSeeAll) }
    }
}

@Composable
private fun SongCard(song: Song, onClick: () -> Unit) {
    Column(Modifier.width(128.dp).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AlbumArt(song.artworkPath, song.album, Modifier.size(128.dp), shape = SleeveShape, decorative = true, artist = song.artist)
        Text(song.displayTitle(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            displayArtist(song.artist),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

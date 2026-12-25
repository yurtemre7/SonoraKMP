package de.yurtemre.sonora.ui.screens.home.dashboard.shelf

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.HomePrefs
import de.yurtemre.sonora.shared.model.HomeShelf
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.DevBadge
import de.yurtemre.sonora.ui.components.SonoraInsets
import de.yurtemre.sonora.ui.format.DurationFormat
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.navigation.Stats
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeActions
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeDock
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeIcons
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeTabs
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeTitle
import de.yurtemre.sonora.ui.screens.home.dashboard.LowHeight
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeUi
import de.yurtemre.sonora.ui.screens.home.dashboard.NowLoaded
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import de.yurtemre.sonora.ui.theme.tabular

/** From this text size on the records lie, so their names grow with the setting. */
internal const val LYING_FONT_SCALE = 1.3f

private val MinSpine = 150.dp
private val MaxSpine = 640.dp
private val MaxSlab = 360.dp
/** Width of the text part of a slab that opens beside its spine. */
private val BesideText = 192.dp

/**
 * The Shelf: the user's albums as record spines. A tap pulls one out, and it runs into a slab of its own colour with the
 * cover and the play button; the names at the bottom are other shelves. Lying records (a setting, and always with
 * large text) make a pile that is read from top to bottom.
 */
@Composable
internal fun ShelfHome(home: HomeUi, weekly: List<Song>, prefs: HomePrefs, now: NowLoaded, actions: HomeActions, modifier: Modifier = Modifier) {
    val res = LocalResources.current
    val shelves = remember(home, weekly, prefs.shelves, res) { shelvesOf(home, weekly, prefs, res) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    // The record pulled out of each shelf, by key: it stays out while the order around it changes and after a rotation.
    var pulled by rememberSaveable { mutableStateOf(emptyMap<String, String>()) }
    val shelf = shelves.firstOrNull { it.first.key == chosen } ?: shelves.firstOrNull { it.first != HomeShelf.Mixes } ?: shelves.firstOrNull()
    val names = @Composable { m: Modifier -> HomeTabs(shelves.map { it.first }, shelf?.first, { it.key }, { stringResource(it.shelfLabel) }, { chosen = it.key }, m) }

    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).windowInsetsPadding(SonoraInsets.top)) {
        val low = maxHeight < LowHeight
        val lying = prefs.shelfLying || LocalDensity.current.fontScale >= LYING_FONT_SCALE
        val narrow = maxWidth < 360.dp
        Column(Modifier.fillMaxSize()) {
            if (low) Row(Modifier.fillMaxWidth().height(60.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (this@BoxWithConstraints.maxWidth >= 640.dp) ShelfHeading(prefs, actions, Modifier.width(200.dp).padding(start = 16.dp), small = true)
                names(Modifier.weight(1f).padding(end = 8.dp))
                HomeDock(actions, compact = true)
                HomeIcons(actions)
            } else {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    ShelfHeading(prefs, actions, Modifier.weight(1f), small = false)
                    HomeIcons(actions)
                }
                ShelfSummary(home, actions)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (shelf == null) Text(
                    stringResource(R.string.home_shelf_empty), Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                ) else key(shelf.first) {
                    val key = pulled[shelf.first.key]
                    Records(
                        shelf.first, shelf.second, shelf.second.firstOrNull { it.key == key } ?: shelf.second.first(),
                        { pulled = pulled + (shelf.first.key to it.key) }, prefs, now, actions, lying, low, narrow,
                    )
                }
            }
            if (!low) Row(Modifier.fillMaxWidth().height(76.dp).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                names(Modifier.weight(1f).padding(end = 12.dp))
                HomeDock(actions)
            }
        }
    }
}

@Composable
private fun ShelfHeading(prefs: HomePrefs, actions: HomeActions, modifier: Modifier, small: Boolean) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HomeTitle(
            prefs.shelfName.ifBlank { stringResource(R.string.home_shelf_title) }, stringResource(R.string.home_shelf_rename), actions.rename,
            Modifier.weight(1f, fill = false), small = small,
        )
        if (!small) DevBadge()
    }
}

/** How much is on the shelf and how long it was listened to this week. */
@Composable
private fun ShelfSummary(home: HomeUi, actions: HomeActions) {
    val albums = pluralStringResource(R.plurals.album_count, home.recordCount, home.recordCount)
    val week = home.week?.let { DurationFormat.compactText(LocalContext.current, it.totalMs / 1000) }
    Text(
        if (week == null) albums else stringResource(R.string.home_shelf_summary, albums, week),
        Modifier.clickable(onClickLabel = stringResource(R.string.home_open_stats)) { actions.navigate(Stats) }.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
        style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

internal val HomeShelf.shelfLabel: Int get() = when (this) {
    HomeShelf.Handpicked -> R.string.home_shelf_handpicked
    HomeShelf.GoOn -> R.string.home_shelf_go_on
    HomeShelf.Mixes -> R.string.home_shelf_mixes
    HomeShelf.Forgotten -> R.string.home_shelf_forgotten
    HomeShelf.NewHere -> R.string.home_shelf_new_here
    HomeShelf.Unheard -> R.string.home_shelf_unheard
    HomeShelf.Colours -> R.string.home_shelf_colours
}

@Composable
private fun Records(
    shelf: HomeShelf, items: List<ShelfItem>, out: ShelfItem, onPull: (ShelfItem) -> Unit, prefs: HomePrefs, now: NowLoaded, actions: HomeActions,
    lying: Boolean, low: Boolean, narrow: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val reduce = LocalReduceMotion.current
    var menu by remember { mutableStateOf(false) }
    fun colorsOf(index: Int): SpineColors {
        val seed = items[index].seed
        return if (prefs.spineCoverColours && seed != null) spineColors(Color(seed), scheme) else themeSpineColors(index, scheme)
    }
    val outAt = items.indexOf(out)
    val colors = remember(items, outAt, scheme, prefs.spineCoverColours) { colorsOf(outAt) }
    val fill by animateColorAsState(colors.fill, if (reduce) snap() else tween(200), label = "slab")
    val tap = { item: ShelfItem ->
        if (item.key == out.key) { item.opens?.let(actions.navigate); Unit } else {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            onPull(item)
        }
    }
    val hold = { item: ShelfItem ->
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        onPull(item)
        menu = true
    }
    val slab = @Composable { cover: Dp, place: SlabPlace, m: Modifier ->
        RecordSlab(out, shelf, colors, if (place == SlabPlace.Below) fill else colors.fill, cover, place, now, prefs.handpicked, actions, menu, { menu = it }, m)
    }
    val all = stringResource(if (shelf == HomeShelf.Mixes) R.string.home_shelf_all_playlists else R.string.home_shelf_all_albums)
    val openAll = { actions.openTab(if (shelf == HomeShelf.Mixes) LibraryTab.Playlists else LibraryTab.Albums) }
    val end = SpineColors(scheme.surfaceContainerHighest, scheme.onSurface)
    val label = @Composable { i: Int -> stringResource(R.string.home_shelf_spine_cd, items[i].title, items[i].subtitle, i + 1, items.size) }

    // One list state for all layouts, so turning the phone keeps the place on the shelf.
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (outAt - 1).coerceAtLeast(0))
    LaunchedEffect(out.key, lying) { state.reveal(items.indexOfFirst { it.key == out.key }, reduce) }

    if (lying) {
        LazyColumn(
            Modifier.fillMaxSize(), state, PaddingValues(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(SpineGap),
        ) {
            itemsIndexed(items, key = { _, it -> it.key }) { i, item ->
                val on = item.key == out.key
                val c = remember(items, i, scheme, prefs.spineCoverColours) { colorsOf(i) }
                Column {
                    LyingSpine(item, c, on, label(i), { tap(item) }, { hold(item) }, { playItem(item, now, actions) })
                    if (on) slab(if (narrow) 112.dp else 140.dp, SlabPlace.InPile, Modifier.fillMaxWidth())
                }
            }
            item(key = END) {
                Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).background(end.fill).clickable(onClick = openAll).padding(16.dp), Alignment.CenterStart) {
                    Text(all, color = end.ink, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val room = maxHeight
        val cover = if (narrow) 152.dp else 168.dp
        val height = if (low) (room - 4.dp).coerceAtLeast(MinSpine) else (room - cover - SpineDrop - 8.dp).coerceIn(MinSpine, MaxSpine)
        val slabHeight = if (low) height else (room - height - SpineDrop - 8.dp).coerceIn(cover, maxOf(cover, minOf(MaxSlab, maxWidth * 0.47f)))
        val widths = remember(items, prefs.spineWidth, maxWidth, low) {
            // The record that opens in the row takes its own room, so there is nothing left to share out.
            spineWidths(items, prefs.spineWidth, if (low) 0.dp else maxWidth - 32.dp, SpineGap)
        }
        // It scrolls only when the window is too low for the shelf, but it always passes the pull on to search and Library.
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            LazyRow(
                Modifier.fillMaxWidth().height(if (low) height else height + SpineDrop), state, PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(SpineGap),
            ) {
                itemsIndexed(items, key = { _, it -> it.key }) { i, item ->
                    val on = item.key == out.key
                    val c = remember(items, i, scheme, prefs.spineCoverColours) { colorsOf(i) }
                    Row {
                        StandingSpine(item, c, widths[i], height, on, label(i), { tap(item) }, { hold(item) }, { playItem(item, now, actions) }, drops = !low)
                        if (low && on) slab(slabHeight, SlabPlace.Beside, Modifier.width(slabHeight + BesideText).clip(SlabShape))
                    }
                }
                item(key = END) { EndSpine(all, end, 48.dp, height, openAll) }
            }
            if (!low) slab(slabHeight, SlabPlace.Below, Modifier.fillMaxWidth())
        }
    }
}

private const val END = "end"
private val SlabShape = RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)

/** Brings the pulled record into view when it is cut off or away. */
private suspend fun LazyListState.reveal(index: Int, reduce: Boolean) {
    if (index < 0) return
    val info = layoutInfo
    val shown = info.visibleItemsInfo.firstOrNull { it.index == index }
    if (shown != null && shown.offset >= 0 && shown.offset + shown.size <= info.viewportEndOffset) return
    val before = (index - 1).coerceAtLeast(0)
    if (reduce || shown == null) scrollToItem(before) else animateScrollToItem(before)
}

package de.yurtemre.sonora.ui.screens.home.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.home.Bookmark
import de.yurtemre.sonora.shared.home.ShelfRecord
import de.yurtemre.sonora.shared.home.WordMix
import de.yurtemre.sonora.shared.model.AlbumRef
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.AppDropdownMenu
import de.yurtemre.sonora.ui.components.AppMenuItem
import de.yurtemre.sonora.ui.navigation.Album
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.theme.SleeveShape
import de.yurtemre.sonora.ui.theme.sleeveStyle

/** What the home screens can do; the drawing of them needs nothing else from the app. */
@Immutable
class HomeActions(
    val navigate: (NavKey) -> Unit = {},
    val openTab: (LibraryTab) -> Unit = {},
    val openLibrary: () -> Unit = {},
    val search: () -> Unit = {},
    val change: () -> Unit = {},
    val settings: () -> Unit = {},
    /** Opens the dialog for the name on the screen: the user's, the shelf's or the jukebox's. */
    val rename: () -> Unit = {},
    private val onPlay: (songs: List<Song>, index: Int, positionMs: Long, playlistId: String?) -> Unit = { _, _, _, _ -> },
    private val onShuffle: (List<Song>, playlistId: String?) -> Unit = { _, _ -> },
    val togglePlay: () -> Unit = {},
    val playAsRecord: (List<Song>, sideB: Boolean) -> Unit = { _, _ -> },
    val shuffleAll: () -> Unit = {},
    val shuffleRandom: (LibraryTab) -> Unit = {},
    val editHandpicked: ((List<AlbumRef>) -> List<AlbumRef>) -> Unit = {},
    val chooseWords: (WordMix.Choice) -> Unit = {},
    /** Stores what the places of the jukebox hold. */
    val stockJukebox: (List<String?>) -> Unit = {},
) {
    fun play(songs: List<Song>, index: Int = 0, positionMs: Long = 0, playlistId: String? = null) = onPlay(songs, index, positionMs, playlistId)
    fun shuffle(songs: List<Song>, playlistId: String? = null) = onShuffle(songs, playlistId)
    fun open(record: ShelfRecord) = navigate(Album(record.album.name, record.album.artist))
}

/** What the player has loaded, as far as Home shows it. */
@Immutable
data class NowLoaded(val song: Song? = null, val isPlaying: Boolean = false)

/** The song of [record] that is loaded now, as its place in the album; -1 when another album is. */
internal fun NowLoaded.placeIn(record: ShelfRecord): Int = song?.let { s -> record.album.songs.indexOfFirst { it.id == s.id } } ?: -1

/** Where to go on with [record]; nothing while the player has the album loaded, because it knows better. */
internal fun ShelfRecord.goOn(now: NowLoaded): Bookmark? = bookmark?.takeIf { now.placeIn(this) < 0 && it.trackIndex in album.songs.indices }

/** Search, change Home and settings: the same three in the same corner of every style; [search] is off where a field does it. */
@Composable
internal fun RowScope.HomeIcons(actions: HomeActions, search: Boolean = true) {
    if (search) IconButton(onClick = actions.search) { Icon(Icons.Rounded.Search, stringResource(R.string.home2_search)) }
    IconButton(onClick = actions.change) { Icon(Icons.Rounded.Edit, stringResource(R.string.home_change)) }
    IconButton(onClick = actions.settings) { Icon(Icons.Rounded.Settings, stringResource(R.string.home_action_settings)) }
}

/** Library and Shuffle all, in the bottom right corner of every style. A long press on Shuffle offers random picks. */
@Composable
internal fun HomeDock(actions: HomeActions, modifier: Modifier = Modifier, compact: Boolean = false, wide: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    val picks = listOf(
        Triple(LibraryTab.Songs, Icons.Rounded.MusicNote, stringResource(R.string.home_tile_shuffle_songs)),
        Triple(LibraryTab.Albums, Icons.Rounded.Album, stringResource(R.string.home_tile_shuffle_album)),
        Triple(LibraryTab.Artists, Icons.Rounded.Person, stringResource(R.string.home_tile_shuffle_artist)),
        Triple(LibraryTab.Playlists, Icons.Rounded.QueueMusic, stringResource(R.string.home_tile_shuffle_playlist)),
    )
    fun pick(tab: LibraryTab) = if (tab == LibraryTab.Songs) actions.shuffleAll() else actions.shuffleRandom(tab)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledIconButton(
            onClick = actions.openLibrary,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = cs.surfaceContainerHighest, contentColor = cs.onSurface),
            modifier = Modifier.size(48.dp),
        ) { Icon(Icons.Rounded.LibraryMusic, stringResource(R.string.home_open_library)) }
        Box(if (wide) Modifier.weight(1f) else Modifier) {
            val label = stringResource(R.string.home_card_shuffle_all_cd)
            Surface(
                color = cs.primary,
                contentColor = cs.onPrimary,
                shape = CircleShape,
                modifier = Modifier
                    .then(if (wide) Modifier.fillMaxWidth().heightIn(min = 56.dp) else Modifier.size(if (compact) 48.dp else 56.dp))
                    .clip(CircleShape)
                    .combinedClickable(
                        role = Role.Button,
                        onLongClickLabel = stringResource(R.string.home_shuffle_more),
                        onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true },
                        onClick = { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate); actions.shuffleAll() },
                    )
                    .semantics {
                        contentDescription = label
                        customActions = picks.drop(1).map { (tab, _, text) -> CustomAccessibilityAction(text) { pick(tab); true } }
                    },
            ) {
                if (wide) Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Shuffle, null)
                    Text(picks.first().third, Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.titleMedium)
                } else Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Shuffle, null) }
            }
            AppDropdownMenu(menu, { menu = false }) {
                picks.forEach { (tab, icon, text) -> AppMenuItem(icon, text, { menu = false; pick(tab) }) }
            }
        }
    }
}

/** Below this height (a phone held sideways) what is at the bottom otherwise moves up beside the title. */
internal val LowHeight = 440.dp

private val TitleStyle: TextStyle = sleeveStyle(32, 38, 700, 80f)
private val TabStyle: TextStyle = sleeveStyle(22, 28, 700, 80f)

/** The name of the screen; the user's own, so a tap changes it. A long one gets smaller before it is cut. */
@Composable
internal fun HomeTitle(text: String, tapLabel: String, onTap: () -> Unit, modifier: Modifier = Modifier, small: Boolean = false) {
    val style = if (small) TabStyle else TitleStyle
    Text(
        text, modifier.clickable(onClickLabel = tapLabel, onClick = onTap).padding(vertical = 4.dp).semantics { heading() },
        style = style, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = style.fontSize * 0.65f, maxFontSize = style.fontSize, stepSize = 1.sp),
    )
}

/** Large words side by side, one of them chosen, for the bottom of the screen next to the [HomeDock]. */
@Composable
internal fun <T : Any> HomeTabs(
    tabs: List<T>, selected: T?, key: (T) -> Any, label: @Composable (T) -> String, onSelect: (T) -> Unit, modifier: Modifier,
    spoken: @Composable (T) -> String = label,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val at = tabs.indexOf(selected)
    val state = rememberLazyListState(at.coerceAtLeast(0))
    LaunchedEffect(at) {
        val shown = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == at }
        if (at >= 0 && (shown == null || shown.offset < 0 || shown.offset + shown.size > state.layoutInfo.viewportEndOffset)) state.animateScrollToItem(at)
    }
    LazyRow(
        modifier.selectableGroup(), state, PaddingValues(start = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        items(tabs, key = key) { tab ->
            val on = tab == selected
            val words = spoken(tab)
            Box(
                Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(SleeveShape).background(if (on) cs.secondary else Color.Transparent)
                    .selectable(on, role = Role.Tab) {
                        if (!on) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(tab)
                    }.padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label(tab), Modifier.semantics { contentDescription = words }, color = if (on) cs.onSecondary else cs.onSurface, style = TabStyle, maxLines = 1)
            }
        }
    }
}


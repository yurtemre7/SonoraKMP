package de.yurtemre.sonora.ui.screens.home.tabs

import de.yurtemre.sonora.ui.components.displayArtist
import androidx.compose.foundation.layout.Box
import de.yurtemre.sonora.ui.components.preferredArtistImage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.shared.library.GridZoom
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.components.pinchToZoomColumns
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.library.ScrollSection
import de.yurtemre.sonora.shared.model.ArtistGroup
import de.yurtemre.sonora.ui.components.ArtistAvatar
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.components.FastScroller
import de.yurtemre.sonora.ui.components.binLabel
import de.yurtemre.sonora.ui.components.binStarts
import de.yurtemre.sonora.ui.components.binsOf
import de.yurtemre.sonora.ui.components.countBand
import de.yurtemre.sonora.ui.components.letterBin
import de.yurtemre.sonora.shared.model.ArtistSort
import androidx.compose.runtime.remember
import de.yurtemre.sonora.ui.components.SectionHeader
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.screens.home.HomeTabReselect
import de.yurtemre.sonora.ui.screens.home.HomeTabState
import org.koin.compose.koinInject

/** What a row or tile offers TalkBack for changing the layout; a null label means that step is at its end. */
private class ZoomActions(
    val layout: String,
    val biggerLabel: String?,
    val smallerLabel: String?,
    val onBigger: () -> Unit,
    val onSmaller: () -> Unit,
)

private fun Modifier.zoomActions(z: ZoomActions): Modifier = semantics(mergeDescendants = true) {
    stateDescription = z.layout
    customActions = listOfNotNull(
        z.biggerLabel?.let { CustomAccessibilityAction(it) { z.onBigger(); true } },
        z.smallerLabel?.let { CustomAccessibilityAction(it) { z.onSmaller(); true } },
    )
}

/** Artists tab (UI-10): cookie avatars, album/song counts, tap → Artist. */
@Composable
fun ArtistsTab(state: HomeTabState, onOpen: (ArtistGroup) -> Unit) {
    val playback = koinInject<PlaybackConnection>()
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val artists = state.artists
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val settings = koinInject<SettingsRepository>()
    // null until the stored value is read, so a grid user never sees a one-frame list.
    val stored by remember(settings) { settings.settings.map { it.artistGridColumns }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(null as Int?)
    val current by rememberUpdatedState(stored ?: GridZoom.LIST)
    val showGrid by rememberUpdatedState(stored != null && stored != GridZoom.LIST)
    fun zoom(scale: Float) {
        val next = GridZoom.stepListOrGrid(current, scale)
        if (next != current) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            scope.launch { settings.setArtistGridColumns(next) }
        }
    }

    LaunchedEffect(listState, gridState) {
        HomeTabReselect.events.collect {
            if (it == LibraryTab.Artists) {
                // Only the visible state is laid out; scrolling the other would wait for a layout forever.
                if (showGrid) gridState.animateScrollToItem(0) else listState.animateScrollToItem(0)
            }
        }
    }

    // Both modes show the same flat sequence with the same keys, so the first visible index carries across.
    var lastGrid by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(stored) {
        val v = stored ?: return@LaunchedEffect
        val grid = v != GridZoom.LIST
        val prev = lastGrid
        lastGrid = grid
        if (prev != null && prev != grid) {
            if (grid) gridState.scrollToItem(listState.firstVisibleItemIndex)
            else listState.scrollToItem(gridState.firstVisibleItemIndex)
        }
    }

    when {
        !state.loaded || stored == null -> Unit
        state.totalCount == 0 -> EmptyState(
            icon = Icons.Rounded.Person,
            title = stringResource(R.string.library_artists_empty),
            subtitle = stringResource(R.string.library_library_empty_subtitle),
            modifier = Modifier.fillMaxSize(),
        )
        artists.isEmpty() -> EmptyState(
            icon = Icons.Rounded.SearchOff,
            title = stringResource(R.string.library_artists_no_match),
            subtitle = stringResource(R.string.library_no_match_subtitle, state.query.trim()),
            modifier = Modifier.fillMaxSize(),
        )
        else -> Box(Modifier.fillMaxSize()) {
            val sort = ArtistSort.fromStorage(state.sort.key)
            val bins = remember(artists, sort) {
                binsOf(artists) {
                    when (sort) {
                        ArtistSort.Albums -> countBand(it.albums.size)
                        ArtistSort.Songs -> countBand(it.songs.size)
                        else -> letterBin(it.name)
                    }
                }
            }
            val labels = bins.map { binLabel(it.key) }
            val starts = remember(bins) { binStarts(bins) }
            val columns = stored ?: GridZoom.LIST
            val layoutDescription = if (columns == GridZoom.LIST) {
                stringResource(R.string.library_artists_layout_list)
            } else {
                stringResource(R.string.library_artists_layout_columns, columns)
            }
            // Pinch is never the only way: the same steps are accessibility actions on each row or tile
            // (the merged, focusable node), left out at the ends.
            val zoomActions = ZoomActions(
                layout = layoutDescription,
                biggerLabel = if (columns == GridZoom.LIST) null else stringResource(R.string.library_artists_zoom_in),
                smallerLabel = if (columns == GridZoom.MAX) null else stringResource(R.string.library_artists_zoom_out),
                onBigger = { zoom(GridZoom.ZOOM_IN_THRESHOLD) },
                onSmaller = { zoom(GridZoom.ZOOM_OUT_THRESHOLD) },
            )
            val zoomModifier = Modifier.fillMaxSize().pinchToZoomColumns { zoom(it) }
            if (columns == GridZoom.LIST) {
                LazyColumn(state = listState, modifier = zoomModifier) {
                    bins.forEach { bin ->
                        items(bin.items, key = { it.key() }, contentType = { "artist" }) { artist -> ArtistRow(artist, zoomActions) { onOpen(artist) } }
                    }
                }
                FastScroller(listState, labels, starts, Modifier.align(Alignment.CenterEnd))
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = gridState,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = zoomModifier,
                ) {
                    bins.forEach { bin ->
                        gridItems(bin.items, key = { it.key() }, contentType = { "artist" }) { artist -> ArtistCell(artist, zoomActions) { onOpen(artist) } }
                    }
                }
                FastScroller(gridState, labels, starts, Modifier.align(Alignment.CenterEnd))
            }
        }
    }
}

@Composable
private fun ArtistRow(artist: ArtistGroup, zoom: ZoomActions, onClick: () -> Unit) {
    val counts = stringResource(
        R.string.library_count_separator,
        pluralStringResource(R.plurals.album_count, artist.albums.size, artist.albums.size),
        pluralStringResource(R.plurals.song_count, artist.songs.size, artist.songs.size),
    )
    ListItem(
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick).zoomActions(zoom),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
        leadingContent = {
            ArtistAvatar(preferredArtistImage(artist.localImagePath) ?: artist.songs.firstNotNullOfOrNull { it.artworkPath }, artist.name, Modifier.size(56.dp))
        },
        headlineContent = { Text(displayArtist(artist.name), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(counts, maxLines = 1) },
        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
    )
}

@Composable
private fun ArtistCell(artist: ArtistGroup, zoom: ZoomActions, onClick: () -> Unit) {
    val counts = stringResource(
        R.string.library_count_separator,
        pluralStringResource(R.plurals.album_count, artist.albums.size, artist.albums.size),
        pluralStringResource(R.plurals.song_count, artist.songs.size, artist.songs.size),
    )
    Column(Modifier.clickable(role = Role.Button, onClick = onClick).zoomActions(zoom)) {
        ArtistAvatar(
            preferredArtistImage(artist.localImagePath) ?: artist.songs.firstNotNullOfOrNull { it.artworkPath },
            artist.name,
            Modifier.fillMaxWidth().aspectRatio(1f),
        )
        Text(
            displayArtist(artist.name),
            Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            counts,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

package de.yurtemre.sonora.ui.screens.home.dashboard.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.CardsLook
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.AlbumArt
import de.yurtemre.sonora.ui.components.PulseButton
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.navigation.icon
import de.yurtemre.sonora.ui.navigation.labelRes
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeActions
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.themeSpineColors
import de.yurtemre.sonora.ui.theme.LocalSleeveExtras
import de.yurtemre.sonora.ui.theme.SleeveShape

/** Play for [info]. It says what it plays; where the player has it loaded it also pauses. */
@Composable
internal fun PlayDot(info: CardInfo, container: Color, content: Color, size: Dp = 48.dp) {
    val play = info.play ?: return
    val label = stringResource(R.string.home_jump_play_cd, info.plays)
    // One button for both, so TalkBack does not lose it when the music starts.
    if (info.playing != null) return PulseButton(info.playing, play, size = size, container = container, content = content, playLabel = label)
    Surface(play, Modifier.size(size), shape = CircleShape, color = container, contentColor = content) {
        Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.PlayArrow, label, Modifier.size(size * 0.55f)) }
    }
}

/** The ground of a card and its tap. Where the tap starts music, TalkBack says so. */
@Composable
internal fun Modifier.card(info: CardInfo, fill: Color): Modifier =
    clip(SleeveShape).background(fill).clickable(onClickLabel = if (info.open == null) stringResource(R.string.home_jump_play_cd, info.plays) else null, onClick = info.tap)

/** Up to four covers as one square; fewer than four show the first. */
@Composable
internal fun Collage(covers: List<Song>, size: Dp, shape: Shape = SleeveShape) {
    if (covers.isEmpty()) return
    if (covers.size < 4) return Cover(covers[0], Modifier.size(size), shape)
    Column(Modifier.size(size).clip(shape)) {
        covers.chunked(2).forEach { row -> Row(Modifier.weight(1f)) { row.forEach { Cover(it, Modifier.weight(1f).fillMaxHeight(), RectangleShape, text = false) } } }
    }
}

@Composable
internal fun Cover(song: Song, modifier: Modifier, shape: Shape = SleeveShape, text: Boolean = true) =
    AlbumArt(song.artworkPath, song.album, modifier, shape = shape, decorative = true, artist = song.artist, placeholderText = text)

/** The name of a card whose content is covers; where there is a page with all of it, the whole line opens that. */
@Composable
internal fun CardHeader(info: CardInfo, modifier: Modifier = Modifier) {
    val open = info.open
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (open != null) Modifier.clickable(onClickLabel = stringResource(R.string.home_see_all), onClick = open) else Modifier)
            .padding(horizontal = 16.dp).semantics(mergeDescendants = true) { heading() },
        Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
    ) {
        Text(info.title, style = LocalSleeveExtras.current.sectionHeader, color = MaterialTheme.colorScheme.onSurface)
        if (open != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A tap does what the tile stands for, a long press plays it. */
@Composable
internal fun Modifier.tile(tile: CardTile): Modifier {
    val haptics = LocalHapticFeedback.current
    return combinedClickable(
        onLongClickLabel = stringResource(R.string.home_jump_play_cd, tile.title),
        onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); tile.play() }, onClick = tile.tap,
    )
}

/** Covers side by side, then the way to all of them. */
@Composable
internal fun TileRow(info: CardInfo, size: Dp, shape: Shape = SleeveShape) = LazyRow(
    contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    items(info.tiles, key = { it.key }) { tile ->
        Column(Modifier.width(size).clip(SleeveShape).tile(tile), Arrangement.spacedBy(2.dp)) {
            tile.cover?.let { Cover(it, Modifier.size(size), shape) }
            Text(tile.title, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(tile.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    info.open?.let { open -> item(key = "see_all") { SeeAll(open, Modifier.size(size), shape) } }
}

@Composable
private fun SeeAll(onClick: () -> Unit, modifier: Modifier, shape: Shape) = Surface(onClick, modifier, shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
    Column(Modifier.padding(8.dp), Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.home_see_all), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Songs, Albums, Artists, Playlists: a tap opens the Library there, a long press shuffles from it. */
@Composable
internal fun LibraryTiles(look: CardsLook, actions: HomeActions, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    // Large words need the whole width.
    val columns = if (LocalDensity.current.fontScale >= 1.3f) 1 else 2
    Column(modifier, Arrangement.spacedBy(if (look == CardsLook.Compact) 6.dp else 12.dp)) {
        LibraryTab.entries.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(if (look == CardsLook.Compact) 6.dp else 12.dp)) {
                row.forEach { tab ->
                    val colors = if (look == CardsLook.Mixed) themeSpineColors(tab.ordinal, cs) else null
                    Row(
                        Modifier.weight(1f).clip(SleeveShape).background(colors?.fill ?: cs.surfaceContainerHigh)
                            .combinedClickable(
                                onLongClickLabel = stringResource(tab.shuffleRes),
                                onLongClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (tab == LibraryTab.Songs) actions.shuffleAll() else actions.shuffleRandom(tab)
                                },
                                onClick = { actions.openTab(tab) },
                            )
                            .heightIn(min = if (look == CardsLook.Compact) 48.dp else 64.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
                    ) {
                        Icon(tab.icon, null, tint = colors?.ink ?: cs.primary)
                        Text(stringResource(tab.labelRes), color = colors?.ink ?: cs.onSurface, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private val LibraryTab.shuffleRes: Int get() = when (this) {
    LibraryTab.Songs -> R.string.home_tile_shuffle_songs
    LibraryTab.Albums -> R.string.home_tile_shuffle_album
    LibraryTab.Artists -> R.string.home_tile_shuffle_artist
    LibraryTab.Playlists -> R.string.home_tile_shuffle_playlist
}

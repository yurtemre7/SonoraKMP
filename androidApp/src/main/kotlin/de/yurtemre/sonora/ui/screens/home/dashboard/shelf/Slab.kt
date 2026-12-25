package de.yurtemre.sonora.ui.screens.home.dashboard.shelf

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.AlbumRef
import de.yurtemre.sonora.shared.model.HomeShelf
import de.yurtemre.sonora.shared.record.RecordSides
import de.yurtemre.sonora.ui.components.AlbumArt
import de.yurtemre.sonora.ui.components.AppDropdownMenu
import de.yurtemre.sonora.ui.components.AppMenuItem
import de.yurtemre.sonora.ui.components.PulseButton
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.format.DurationFormat
import de.yurtemre.sonora.ui.format.relativeDayText
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeActions
import de.yurtemre.sonora.ui.screens.home.dashboard.NowLoaded
import de.yurtemre.sonora.ui.screens.home.dashboard.goOn
import de.yurtemre.sonora.ui.screens.home.dashboard.placeIn
import de.yurtemre.sonora.ui.theme.sleeveStyle
import de.yurtemre.sonora.ui.theme.tabular
import java.time.Instant
import java.time.ZoneId

private val SlabTitle: TextStyle = sleeveStyle(24, 27, 700, 80f)
private val SlabArtist: TextStyle = sleeveStyle(14, 20, 500)
private val SlabFacts: TextStyle = sleeveStyle(14, 20, 400).tabular()

/** Where the slab of a pulled record is drawn. */
internal enum class SlabPlace { Below, Beside, InPile }

/** Plays [item] from where it was left; pauses or resumes it when the player already has it. */
internal fun playItem(item: ShelfItem, now: NowLoaded, actions: HomeActions) {
    val record = item.record
    val bookmark = record?.goOn(now)
    when {
        record != null && now.placeIn(record) >= 0 -> actions.togglePlay()
        bookmark != null -> actions.play(item.songs, bookmark.trackIndex, bookmark.positionMs)
        else -> actions.play(item.songs, playlistId = item.playlistId)
    }
}

/**
 * The pulled record itself, in the colour of its spine: cover, what it goes on with, play and Side B. [cover] is the
 * edge of the square cover; next to the text it is also the height of the slab, in the pile large text may need more.
 */
@Composable
internal fun RecordSlab(
    item: ShelfItem, shelf: HomeShelf, colors: SpineColors, fill: Color, cover: Dp, place: SlabPlace,
    now: NowLoaded, handpicked: List<AlbumRef>, actions: HomeActions, menuOpen: Boolean, onMenu: (Boolean) -> Unit, modifier: Modifier = Modifier,
) {
    val open: () -> Unit = { item.opens?.let(actions.navigate) }
    val pile = place == SlabPlace.InPile
    Row(modifier.background(fill).then(if (pile) Modifier.heightIn(min = cover) else Modifier.height(cover))) {
        val art = item.songs.firstOrNull { it.artworkPath != null }?.artworkPath
        // The spine and the text name the album already, so the cover is only the larger thing to tap.
        AlbumArt(
            art, item.title, Modifier.size(cover).then(if (item.opens != null) Modifier.clickable(onClick = open) else Modifier).clearAndSetSemantics { },
            shape = RectangleShape, decorative = true, artist = item.subtitle,
        )
        Box(Modifier.weight(1f).then(if (pile) Modifier else Modifier.fillMaxHeight())) {
            Column(Modifier.then(if (pile) Modifier else Modifier.fillMaxHeight()).padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 10.dp)) {
                val text = slabText(item, shelf, now)
                Text(text.first, Modifier.padding(end = 34.dp), color = colors.ink, style = SlabTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(text.second, Modifier.padding(top = 3.dp), color = colors.ink, style = SlabArtist, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(text.third, color = colors.ink, style = SlabFacts, maxLines = if (pile) 2 else 1, overflow = TextOverflow.Ellipsis)
                if (pile) Spacer(Modifier.height(12.dp)) else Spacer(Modifier.weight(1f))
                Buttons(item, colors, if (cover < 160.dp) 48.dp else 60.dp, now, actions)
            }
            Box(Modifier.align(Alignment.TopEnd)) {
                IconButton(onClick = { onMenu(true) }) {
                    Icon(Icons.Rounded.MoreVert, stringResource(R.string.home_shelf_more_cd, item.title), tint = colors.ink)
                }
                AppDropdownMenu(menuOpen, { onMenu(false) }) { SlabMenu(item, shelf, now, handpicked, actions) { onMenu(false) } }
            }
        }
    }
}

/** Title, artist and one line of facts: about the song it goes on with, else about the whole record. */
@Composable
private fun slabText(item: ShelfItem, shelf: HomeShelf, now: NowLoaded): Triple<String, String, String> {
    val record = item.record
    val place = record?.let { now.placeIn(it) } ?: -1
    val bookmark = record?.goOn(now)
    val count = item.songs.size
    val facts = when {
        place >= 0 -> stringResource(R.string.home_shelf_song, place + 1, count)
        bookmark != null && bookmark.positionMs > 0 ->
            stringResource(R.string.home_shelf_song_from, bookmark.trackIndex + 1, count, DurationFormat.clockMs(bookmark.positionMs))
        bookmark != null -> stringResource(R.string.home_shelf_song, bookmark.trackIndex + 1, count)
        shelf == HomeShelf.Forgotten && record?.lastPlayedAtMs != null -> {
            val day = remember(record) { Instant.ofEpochMilli(record.lastPlayedAtMs!!).atZone(ZoneId.systemDefault()).toLocalDate() }
            stringResource(R.string.home_shelf_last_played, relativeDayText(day))
        }
        record == null -> DurationFormat.compactText(LocalContext.current, item.durationMs / 1000)
        else -> stringResource(
            R.string.home_facts, pluralStringResource(R.plurals.song_count, count, count),
            DurationFormat.compactText(LocalContext.current, item.durationMs / 1000),
        )
    }
    val song = if (place >= 0) now.song else bookmark?.let { item.songs[it.trackIndex] }
    return Triple(song?.displayTitle() ?: item.title, item.subtitle, facts)
}

@Composable
private fun Buttons(item: ShelfItem, colors: SpineColors, size: Dp, now: NowLoaded, actions: HomeActions) {
    val loaded = item.record != null && now.placeIn(item.record) >= 0
    val sideB = remember(item) { item.record != null && item.songs.size >= MIN_SIDE_TRACKS && RecordSides.session(item.songs).hasTwoSides }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        PulseButton(loaded && now.isPlaying, { playItem(item, now, actions) }, size = size, container = colors.ink, content = colors.fill)
        when {
            sideB -> Outlined({ actions.playAsRecord(item.songs, true) }, colors) {
                Text(stringResource(R.string.record_side_b), Modifier.padding(horizontal = 14.dp), style = sideStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            item.songs.size > 1 -> Outlined({ actions.shuffle(item.songs, item.playlistId) }, colors) {
                Icon(Icons.Rounded.Shuffle, stringResource(R.string.home2_shuffle), Modifier.padding(horizontal = 12.dp))
            }
        }
    }
}

private const val MIN_SIDE_TRACKS = 4
private val sideStyle: TextStyle = sleeveStyle(14, 20, 600)

@Composable
private fun Outlined(onClick: () -> Unit, colors: SpineColors, content: @Composable () -> Unit) {
    Surface(
        onClick = onClick, modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp), shape = CircleShape,
        color = Color.Transparent, contentColor = colors.ink, border = BorderStroke(2.dp, colors.ink),
    ) { Box(contentAlignment = Alignment.Center) { content() } }
}

@Composable
private fun SlabMenu(item: ShelfItem, shelf: HomeShelf, now: NowLoaded, handpicked: List<AlbumRef>, actions: HomeActions, close: () -> Unit) {
    val record = item.record
    @Composable
    fun entry(icon: ImageVector, label: Int, run: () -> Unit) =
        AppMenuItem(icon, stringResource(label), { close(); run() })
    entry(Icons.Rounded.PlayArrow, R.string.home_search_play) { actions.play(item.songs, playlistId = item.playlistId) }
    if (record != null && item.songs.size > 1) entry(Icons.Rounded.Album, R.string.record_play_as_record) { actions.playAsRecord(item.songs, false) }
    if (item.songs.size > 1) entry(Icons.Rounded.Shuffle, R.string.home2_shuffle) { actions.shuffle(item.songs, item.playlistId) }
    item.opens?.let { key ->
        entry(Icons.AutoMirrored.Rounded.QueueMusic, if (record != null) R.string.home_shelf_open_album else R.string.home_shelf_open_list) { actions.navigate(key) }
    }
    if (record == null || !record.isKnown) return
    val ref = AlbumRef(record.album.name, record.album.artist)
    val at = handpicked.indexOfFirst { it.key == ref.key }
    if (at < 0) entry(Icons.Rounded.BookmarkAdd, R.string.home_shelf_put) { actions.editHandpicked { it + ref } }
    else entry(Icons.Rounded.BookmarkRemove, R.string.home_shelf_take) { actions.editHandpicked { refs -> refs.filterNot { it.key == ref.key } } }
    if (shelf == HomeShelf.Handpicked && at >= 0) {
        if (at > 0) entry(Icons.AutoMirrored.Rounded.ArrowBack, R.string.home_shelf_forward) { actions.editHandpicked { it.moved(ref, -1) } }
        if (at < handpicked.lastIndex) entry(Icons.AutoMirrored.Rounded.ArrowForward, R.string.home_shelf_back) { actions.editHandpicked { it.moved(ref, 1) } }
    }
}

private fun List<AlbumRef>.moved(ref: AlbumRef, by: Int): List<AlbumRef> {
    val from = indexOfFirst { it.key == ref.key }
    val to = from + by
    return if (from < 0 || to !in indices) this else toMutableList().apply { add(to, removeAt(from)) }
}

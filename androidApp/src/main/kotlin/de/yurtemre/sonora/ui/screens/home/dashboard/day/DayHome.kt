package de.yurtemre.sonora.ui.screens.home.dashboard.day

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.home.DayBlock
import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.library.TimeOfDayMix
import de.yurtemre.sonora.shared.model.HomePrefs
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.AlbumArt
import de.yurtemre.sonora.ui.components.DevBadge
import de.yurtemre.sonora.ui.components.PulseButton
import de.yurtemre.sonora.ui.components.SonoraInsets
import de.yurtemre.sonora.ui.components.displayArtist
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.format.DateFormats
import de.yurtemre.sonora.ui.format.DurationFormat
import de.yurtemre.sonora.ui.format.currentLocale
import de.yurtemre.sonora.ui.format.timeText
import de.yurtemre.sonora.ui.navigation.Album
import de.yurtemre.sonora.ui.navigation.Diary
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeActions
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeDock
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeIcons
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeTabs
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeTitle
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeUi
import de.yurtemre.sonora.ui.screens.home.dashboard.LowHeight
import de.yurtemre.sonora.ui.screens.home.dashboard.NowLoaded
import de.yurtemre.sonora.ui.screens.home.dashboard.goOn
import de.yurtemre.sonora.ui.screens.home.dashboard.page.sentence
import de.yurtemre.sonora.ui.screens.home.dashboard.placeIn
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.SpineColors
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.mixName
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.spineColors
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.themeSpineColors
import de.yurtemre.sonora.ui.theme.sleeveStyle
import de.yurtemre.sonora.ui.theme.tabular
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle as NameStyle
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.minus
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toJavaLocalDateTime

private val BlockTitle: TextStyle = sleeveStyle(26, 29, 700, 80f)
private val NowTitle: TextStyle = sleeveStyle(34, 37, 800, 75f)
private val Small: TextStyle = sleeveStyle(14, 20, 500)
private val Clock: TextStyle = sleeveStyle(16, 22, 600).tabular()
private val Hour: TextStyle = sleeveStyle(14, 20, 600).tabular()

private val BlockShape = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp)
private val MinBlock = 72.dp
private val MaxBlock = 200.dp
/** An hour of music is this tall, so a long evening looks long. */
private const val DP_PER_MINUTE = 1.5f

/** When each part of the day begins (see [TimeOfDayMix.slotFor]). */
private val TimeOfDayMix.Slot.from: Int get() = when (this) {
    TimeOfDayMix.Slot.Morning -> 5
    TimeOfDayMix.Slot.Afternoon -> 12
    TimeOfDayMix.Slot.Evening -> 17
    TimeOfDayMix.Slot.Night -> 22
}

/**
 * The Day: today from top to bottom, one block for each stretch of listening, as tall as it was long and in the colour
 * of its cover. The large block is now, with something to play that fits; under it, outlined, what usually comes later.
 * The weekdays at the bottom turn back to the last six days.
 */
@Composable
internal fun DayHome(home: HomeUi, prefs: HomePrefs, now: NowLoaded, actions: HomeActions, modifier: Modifier = Modifier) {
    val today = home.now.date
    val days = remember(today) { (0..6).map { today.minus(DatePeriod(days = it)) } }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val day = days.firstOrNull { it.toString() == chosen } ?: today
    val locale = currentLocale()
    val weekday = { d: LocalDate -> DateFormats.weekdayName(d.toJavaLocalDate().dayOfWeek, locale) }
    val tabs = @Composable { m: Modifier ->
        HomeTabs(
            days, day, { it.toString() }, { DateFormats.weekdayName(it.toJavaLocalDate().dayOfWeek, locale, NameStyle.SHORT) }, { chosen = it.toString() }, m,
            spoken = { weekday(it) },
        )
    }
    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).windowInsetsPadding(SonoraInsets.top)) {
        val low = maxHeight < LowHeight
        val wide = maxWidth >= 640.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!low || wide) Row(
                    (if (low) Modifier.width(180.dp) else Modifier.weight(1f)).padding(start = 16.dp),
                    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                ) {
                    HomeTitle(weekday(day), stringResource(R.string.home_day_diary), { actions.navigate(Diary) }, Modifier.weight(1f, fill = false), small = low)
                    if (!low) DevBadge()
                }
                if (low) {
                    tabs(Modifier.weight(1f).padding(end = 8.dp))
                    HomeDock(actions, compact = true)
                }
                HomeIcons(actions)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { key(day) { Blocks(day, day == today, home, prefs, now, actions) } }
            if (!low) Row(Modifier.fillMaxWidth().height(76.dp).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                tabs(Modifier.weight(1f).padding(end = 12.dp))
                HomeDock(actions)
            }
        }
    }
}

@Composable
private fun Blocks(day: LocalDate, isToday: Boolean, home: HomeUi, prefs: HomePrefs, now: NowLoaded, actions: HomeActions) {
    val blocks = home.days[day].orEmpty()
    // Now is in view when the screen opens, with the end of what came before above it.
    val state = rememberLazyListState(if (isToday) (blocks.size - 1).coerceAtLeast(0) else 0)
    LaunchedEffect(blocks.size) {
        if (isToday && state.firstVisibleItemIndex > blocks.size) state.scrollToItem((blocks.size - 1).coerceAtLeast(0))
    }
    LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(blocks, key = { _, b -> b.startMs }) { i, block -> Played(block, i, prefs, actions) }
        if (blocks.isEmpty()) item(key = "nothing") {
            Text(
                stringResource(if (isToday) R.string.home_day_nothing_today else R.string.home_day_nothing), Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (isToday) {
            item(key = "now") { Now(home, now, actions) }
            if (prefs.dayLater) itemsIndexed(home.later, key = { _, it -> it.first.name }) { _, (slot, songs) -> Later(home.now.date, slot, songs, actions) }
        } else if (blocks.isNotEmpty()) item(key = "again") {
            val songs = remember(blocks) { blocks.flatMap { it.songs }.distinctBy { it.id } }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                PulseButton(false, { actions.play(songs) }, size = 56.dp)
                Column(Modifier.clickable { actions.play(songs) }) {
                    Text(stringResource(R.string.home_day_again), style = Clock, color = MaterialTheme.colorScheme.onSurface)
                    Text(pluralStringResource(R.plurals.song_count, songs.size, songs.size), style = Small, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** A row of the day: the time on the left, the block beside it up to the edge of the screen. Large text puts the time above. */
@Composable
private fun At(time: String, modifier: Modifier = Modifier, block: @Composable (Modifier) -> Unit) {
    val color = MaterialTheme.colorScheme.onSurface
    if (LocalDensity.current.fontScale >= 1.3f) Column(modifier.fillMaxWidth().padding(start = 16.dp)) {
        Text(time, style = Clock, color = color)
        block(Modifier.fillMaxWidth())
    } else Row(modifier.fillMaxWidth()) {
        Text(time, Modifier.width(84.dp).padding(start = 16.dp, top = 10.dp), style = Hour, color = color, maxLines = 1, softWrap = false)
        block(Modifier.weight(1f))
    }
}

@Composable
private fun colorsOf(seed: Int?, index: Int, prefs: HomePrefs): SpineColors {
    val scheme = MaterialTheme.colorScheme
    return remember(seed, index, prefs.spineCoverColours, scheme) {
        if (prefs.spineCoverColours && seed != null) spineColors(Color(seed), scheme) else themeSpineColors(index, scheme)
    }
}

@Composable
private fun Played(block: DayBlock, index: Int, prefs: HomePrefs, actions: HomeActions) {
    val record = block.record
    val height = (block.playedMs / 60_000f * DP_PER_MINUTE).dp.coerceIn(MinBlock, MaxBlock)
    val songs = pluralStringResource(R.plurals.song_count, block.songs.size, block.songs.size)
    val length = DurationFormat.compactText(LocalContext.current, block.playedMs / 1000)
    At(timeText(Instant.ofEpochMilli(block.startMs))) { m ->
        if (record != null) {
            val c = colorsOf(record.seed, index, prefs)
            Row(m.heightIn(min = height).clip(BlockShape).background(c.fill).clickable { actions.open(record) }, verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).padding(start = 14.dp, top = 10.dp, bottom = 10.dp)) {
                    Text(record.album.name, style = BlockTitle, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.home_facts, songs, length), style = Small, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton({ actions.play(record.album.songs) }, Modifier.padding(4.dp)) {
                    Icon(Icons.Rounded.PlayArrow, stringResource(R.string.home_jump_play_cd, record.album.name), tint = c.ink)
                }
            }
        } else Mixed(block, stringResource(R.string.home_facts, songs, length), height, index, prefs, m, actions)
    }
}

/** A mix of songs: a strip of every cover's colour, as wide as its share. */
@Composable
private fun Mixed(block: DayBlock, facts: String, height: Dp, index: Int, prefs: HomePrefs, modifier: Modifier, actions: HomeActions) {
    val cs = MaterialTheme.colorScheme
    val albums = remember(block) { block.songs.groupBy { it.album to AlbumGrouper.albumArtistOf(it) }.values.sortedByDescending { it.size } }
    val artists = remember(block) { block.songs.groupBy { it.artist }.entries.sortedByDescending { it.value.size }.map { it.key } }
    val title = when {
        block.songs.size == 1 -> block.songs[0].displayTitle()
        artists.size == 1 -> displayArtist(artists[0])
        artists.size == 2 -> stringResource(R.string.home_day_among_2, displayArtist(artists[0]), displayArtist(artists[1]))
        else -> stringResource(R.string.home_day_among_more, displayArtist(artists[0]), displayArtist(artists[1]))
    }
    val single = block.songs.singleOrNull()
    Row(
        modifier.heightIn(min = height).clip(BlockShape).background(cs.surfaceContainerHighest)
            .clickable(onClickLabel = if (single == null) stringResource(R.string.home_search_play) else null) {
                if (single != null) actions.navigate(Album(Placeholders.albumKey(single.album), AlbumGrouper.albumArtistOf(single))) else actions.play(block.songs)
            },
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().height(20.dp)) {
                albums.take(MAX_STRIPS).forEachIndexed { i, songs ->
                    val seed = songs.firstNotNullOfOrNull { it.seedColor }
                    Box(Modifier.weight(songs.size.toFloat()).fillMaxHeight().background(colorsOf(seed, index + i, prefs).fill))
                }
            }
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).padding(start = 14.dp, top = 8.dp, bottom = 10.dp)) {
                    Text(title, style = BlockTitle, color = cs.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(facts, style = Small, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton({ actions.play(block.songs) }, Modifier.padding(4.dp)) {
                    Icon(Icons.Rounded.PlayArrow, stringResource(R.string.home_jump_play_cd, title), tint = cs.onSurface)
                }
            }
        }
    }
}

private const val MAX_STRIPS = 8

/** What fits now: the album left in the middle, else what is usually played at this hour, else the record of the day. */
@Composable
private fun Now(home: HomeUi, now: NowLoaded, actions: HomeActions) {
    val cs = MaterialTheme.colorScheme
    val left = home.leftOff
    val bookmark = left?.goOn(now)
    val today = home.today
    val mix = home.timeMix
    val text: String
    val label: String
    val covers: List<Song>
    val open: (() -> Unit)?
    val play: () -> Unit
    var playing = false
    if (left != null && bookmark != null) {
        text = stringResource(if (bookmark.positionMs > 0) R.string.home_page_left_off else R.string.home_page_left_before, left.album.name, left.album.songs[bookmark.trackIndex].displayTitle())
        label = if (bookmark.positionMs > 0) stringResource(R.string.home_page_go_on_from, DurationFormat.clockMs(bookmark.positionMs)) else stringResource(R.string.home_page_go_on)
        covers = left.album.songs.take(1)
        open = { actions.open(left) }
        play = { actions.play(left.album.songs, bookmark.trackIndex, bookmark.positionMs) }
    } else if (mix.isNotEmpty()) {
        text = stringResource(home.slot.sentence, mix.first().displayTitle())
        label = stringResource(home.slot.mixName)
        covers = mix.distinctBy { it.artworkPath ?: it.album }.take(4)
        open = null
        play = { actions.play(mix) }
    } else if (today != null) {
        val songs = today.album.songs
        text = if (Placeholders.isUnknownArtist(today.album.artist)) stringResource(R.string.home_page_today_no_artist, today.album.name)
        else stringResource(R.string.home_page_today, today.album.name, today.album.artist)
        label = pluralStringResource(R.plurals.home_page_play_album, songs.size, songs.size)
        covers = songs.take(1)
        open = { actions.open(today) }
        val loaded = now.placeIn(today) >= 0
        playing = loaded && now.isPlaying
        play = { if (loaded) actions.togglePlay() else actions.play(songs) }
    } else return
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).background(cs.primary).padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
        Text(timeText(home.now.toInstant()), style = Clock, color = cs.onPrimary)
        Text(text, if (open != null) Modifier.clickable(onClick = open) else Modifier, style = NowTitle, color = cs.onPrimary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PulseButton(playing, play, size = 64.dp, container = cs.onPrimary, content = cs.primary)
            Text(label, Modifier.weight(1f).clickable(onClick = play).padding(vertical = 12.dp), style = Clock, color = cs.onPrimary)
            if (LocalDensity.current.fontScale < 1.3f) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                covers.forEach { AlbumArt(it.artworkPath, it.album, Modifier.size(if (covers.size == 1) 64.dp else 40.dp), decorative = true, artist = it.artist, placeholderText = covers.size == 1) }
            }
        }
    }
}

private fun LocalDateTime.toInstant(): Instant = toJavaLocalDateTime().atZone(ZoneId.systemDefault()).toInstant()

@Composable
private fun Later(day: LocalDate, slot: TimeOfDayMix.Slot, songs: List<Song>, actions: HomeActions) {
    val cs = MaterialTheme.colorScheme
    val start = remember(day, slot) { LocalDateTime(day, LocalTime(slot.from, 0)).toInstant() }
    At(timeText(start)) { m ->
        Row(m.padding(end = 16.dp).heightIn(min = MinBlock).border(BorderStroke(2.dp, cs.outline), RoundedCornerShape(4.dp)), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(start = 14.dp, top = 10.dp, bottom = 10.dp)) {
                Text(stringResource(slot.mixName), style = BlockTitle, color = cs.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.home_day_usually, songs.first().displayTitle()), style = Small, color = cs.onSurfaceVariant)
            }
            IconButton({ actions.play(songs) }, Modifier.padding(4.dp)) {
                Icon(Icons.Rounded.PlayArrow, stringResource(R.string.home_jump_play_cd, stringResource(slot.mixName)), tint = cs.onSurface)
            }
        }
    }
}

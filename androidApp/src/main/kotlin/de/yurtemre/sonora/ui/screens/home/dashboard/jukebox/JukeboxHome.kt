package de.yurtemre.sonora.ui.screens.home.dashboard.jukebox

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.home.Jukebox
import de.yurtemre.sonora.shared.library.SearchMatcher
import de.yurtemre.sonora.shared.library.SearchTarget
import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.HomePrefs
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.AppDropdownMenu
import de.yurtemre.sonora.ui.components.AppMenuItem
import de.yurtemre.sonora.ui.components.DevBadge
import de.yurtemre.sonora.ui.components.DialogAction
import de.yurtemre.sonora.ui.components.SonoraDialog
import de.yurtemre.sonora.ui.components.SonoraInsets
import de.yurtemre.sonora.ui.components.rememberPickerSearch
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeActions
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeDock
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeIcons
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeTitle
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeUi
import de.yurtemre.sonora.ui.screens.home.dashboard.LowHeight
import de.yurtemre.sonora.ui.screens.home.dashboard.NowLoaded
import de.yurtemre.sonora.ui.screens.home.dashboard.placeIn
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.ShelfItem
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.SpineColors
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.mixes
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.playItem
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.spineColors
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.themeSpineColors
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.toItem
import de.yurtemre.sonora.ui.theme.SleeveShape
import de.yurtemre.sonora.ui.theme.sleeveStyle

private val Code: TextStyle = sleeveStyle(32, 34, 800, 75f)
private val PlateTitle: TextStyle = sleeveStyle(17, 19, 700, 80f)
private val KeyStyle: TextStyle = sleeveStyle(28, 32, 800, 80f)

private val MinPlate = 56.dp
private val MaxPlate = 112.dp
private val PlateGap = 4.dp

/**
 * The Jukebox: ten or twenty albums and lists behind large plates, each with a code. A tap on a plate plays it; so do
 * its letter and its number on the keys below, which a thumb reaches without looking. What a code holds stays until the
 * user changes it (hold the plate), so the codes can be learned.
 */
@Composable
internal fun JukeboxHome(home: HomeUi, weekly: List<Song>, prefs: HomePrefs, now: NowLoaded, actions: HomeActions, modifier: Modifier = Modifier) {
    val res = LocalResources.current
    val twenty = prefs.jukeboxTwenty
    val places = remember(twenty) { Jukebox.places(twenty) }
    val lists = remember(home, weekly, res) { mixes(home, weekly, res).associateBy { it.key } }
    val albums = remember(home) { home.records.filter { it.isKnown }.associateBy { it.key } }
    val stock = remember(prefs.jukebox, places, albums, lists) {
        // A playlist or mix can be empty for a while (the weekly mix, before it is ready); its place is kept for it.
        Jukebox.stock(prefs.jukebox, places, { it in albums || it in lists || it in KEPT }, Jukebox.candidates(home.records))
    }
    LaunchedEffect(stock) { if (stock != prefs.jukebox) actions.stockJukebox(stock) }
    val items = remember(stock, albums, lists) { stock.map { key -> key?.let { k -> lists[k] ?: albums[k]?.toItem(res) } } }

    var letter by rememberSaveable { mutableStateOf<Int?>(null) }
    var changing by rememberSaveable { mutableStateOf<Int?>(null) }
    val haptics = LocalHapticFeedback.current
    val play = { place: Int ->
        letter = null
        items[place]?.let { haptics.performHapticFeedback(HapticFeedbackType.Confirm); playItem(it, now, actions) }
        Unit
    }

    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).windowInsetsPadding(SonoraInsets.top)) {
        val low = maxHeight < LowHeight
        // A letter to a column where there is width for five; upright the letters go down the screen.
        val across = low || maxWidth >= 600.dp
        val large = LocalDensity.current.fontScale >= 1.3f
        val keys = prefs.jukeboxKeys && !low
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    HomeTitle(
                        prefs.jukeboxName.ifBlank { stringResource(R.string.home_jukebox_title) }, stringResource(R.string.home_jukebox_rename), actions.rename,
                        Modifier.weight(1f, fill = false), small = low,
                    )
                    if (!low) DevBadge()
                }
                if (low) HomeDock(actions, compact = true)
                HomeIcons(actions)
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val numbers = Jukebox.numbers(twenty)
                val rows: List<List<Int>> = when {
                    across -> (0 until numbers).map { n -> Jukebox.LETTERS.indices.map { Jukebox.place(it, n) } }
                    large -> places.map { listOf(it) }
                    else -> places.chunked(2)
                }
                val height = ((maxHeight - PlateGap * rows.size) / rows.size).coerceIn(MinPlate, if (across) 360.dp else MaxPlate)
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(PlateGap)) {
                    rows.forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(PlateGap)) {
                            row.forEach { place ->
                                Plate(
                                    place, items[place], letter == place / Jukebox.NUMBERS, across, height, prefs, now, actions,
                                    { play(place) }, { changing = place }, Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
            if (keys) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp), Arrangement.spacedBy(6.dp)) {
                Jukebox.LETTERS.forEachIndexed { i, c ->
                    Key(c.toString(), letter == i, true, Modifier.weight(1f)) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        letter = if (letter == i) null else i
                    }
                }
            }
            if (!low) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                if (keys) repeat(Jukebox.numbers(twenty)) { n ->
                    val at = letter
                    Key("${n + 1}", false, at != null && items[Jukebox.place(at, n)] != null, Modifier.weight(1f)) { if (at != null) play(Jukebox.place(at, n)) }
                } else Box(Modifier.weight(1f))
                HomeDock(actions, Modifier.padding(start = 2.dp))
            }
        }
    }
    changing?.let { place ->
        PlatePicker(Jukebox.code(place), lists.values.toList(), home, { key ->
            // An album is in the box once: it moves here from where it was.
            actions.stockJukebox(stock.mapIndexed { i, old -> if (i == place) key else old.takeIf { it != key } })
        }) { changing = null }
    }
}

/** Lists that come and go by themselves. */
private val KEPT = setOf("time", "weekly", "favorites", "recommended", "dust_off")

@Composable
private fun Plate(
    place: Int, item: ShelfItem?, armed: Boolean, tall: Boolean, height: Dp, prefs: HomePrefs, now: NowLoaded, actions: HomeActions,
    onPlay: () -> Unit, onChange: () -> Unit, modifier: Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    val colors = remember(item, place, scheme, prefs.spineCoverColours) {
        when {
            item == null -> SpineColors(scheme.surfaceContainerHighest, scheme.onSurfaceVariant)
            prefs.spineCoverColours && item.seed != null -> spineColors(Color(item.seed), scheme)
            else -> themeSpineColors(place / Jukebox.NUMBERS + place % Jukebox.NUMBERS, scheme)
        }
    }
    val loaded = item?.record != null && now.placeIn(item.record) >= 0
    val code = Jukebox.code(place)
    val title = item?.title ?: stringResource(R.string.home_jukebox_empty)
    val label = if (item == null) "$code: $title" else stringResource(R.string.home_jukebox_plate_cd, code, title, item.subtitle)
    val playLabel = stringResource(if (item == null) R.string.home_jukebox_change else R.string.home_search_play)
    val change = stringResource(R.string.home_jukebox_change)
    val more = stringResource(R.string.home_shelf_more_cd, title)
    val playing = stringResource(if (now.isPlaying) R.string.a11y_state_playing else R.string.a11y_state_paused)
    val tap = { if (item == null) onChange() else onPlay() }
    val hold = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true }
    Box(modifier) {
        val shell = Modifier.fillMaxWidth().heightIn(min = height).clip(SleeveShape).background(colors.fill)
            // The loaded record and the letter that waits for its number get a frame inside the plate.
            .then(if (loaded || armed) Modifier.border(3.dp, if (armed) scheme.secondary else colors.ink, SleeveShape) else Modifier)
            .combinedClickable(onLongClick = hold, onClick = tap)
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                if (loaded) stateDescription = playing
                onClick(playLabel) { tap(); true }
                onLongClick(more) { hold(); true }
                customActions = listOf(CustomAccessibilityAction(change) { onChange(); true })
            }
            .padding(horizontal = 12.dp, vertical = 6.dp)
        val head = @Composable {
            if (loaded && now.isPlaying) Icon(Icons.Rounded.Pause, null, tint = colors.ink) else Text(code, style = Code, color = colors.ink, maxLines = 1, softWrap = false)
        }
        val name = @Composable { m: Modifier -> Text(title, m, style = PlateTitle, color = colors.ink, maxLines = if (tall) 3 else 2, overflow = TextOverflow.Ellipsis) }
        if (tall) Column(shell, Arrangement.SpaceBetween) { head(); name(Modifier) }
        else Row(shell, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { head(); name(Modifier.weight(1f)) }
        AppDropdownMenu(menu, { menu = false }) {
            if (item != null) {
                AppMenuItem(Icons.Rounded.PlayArrow, stringResource(R.string.home_search_play), { menu = false; onPlay() })
                if (item.songs.size > 1) AppMenuItem(Icons.Rounded.Shuffle, stringResource(R.string.home2_shuffle), { menu = false; actions.shuffle(item.songs, item.playlistId) })
                item.opens?.let { key ->
                    AppMenuItem(
                        Icons.AutoMirrored.Rounded.QueueMusic, stringResource(if (item.record != null) R.string.home_shelf_open_album else R.string.home_shelf_open_list),
                        { menu = false; actions.navigate(key) },
                    )
                }
            }
            AppMenuItem(Icons.Rounded.SwapHoriz, change, { menu = false; onChange() })
        }
    }
}

@Composable
private fun Key(text: String, on: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.height(56.dp).clip(MaterialTheme.shapes.medium).background(if (on) cs.secondary else if (enabled) cs.surfaceContainerHighest else cs.surfaceContainerLow)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { selected = on },
        contentAlignment = Alignment.Center,
    ) {
        // The key does not grow, so neither does its letter.
        val style = with(LocalDensity.current) { KeyStyle.copy(fontSize = 28.dp.toSp(), lineHeight = 32.dp.toSp()) }
        Text(text, style = style, color = if (on) cs.onSecondary else if (enabled) cs.onSurface else cs.onSurfaceVariant)
    }
}

private class Pick(val key: String, val title: String, val subtitle: String)

/** Mixes and playlists first, then every album; the search narrows both down. */
@Composable
private fun PlatePicker(code: String, lists: List<ShelfItem>, home: HomeUi, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val all = remember(lists, home) {
        lists.map { Pick(it.key, it.title, it.subtitle) } + home.records.filter { it.isKnown }.map { Pick(it.key, it.album.name, it.album.artist) }
    }
    val rows = rememberPickerSearch(all, query) { picks -> SearchMatcher(picks) { SearchTarget.album(AlbumGroup(it.title, it.subtitle, emptyList())) } }
    SonoraDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_jukebox_pick, code)) },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.home_jukebox_search)) }, singleLine = true)
                if (rows != null && rows.isEmpty()) Text(stringResource(R.string.alarm_pick_empty), Modifier.padding(top = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else if (rows != null) LazyColumn(Modifier.heightIn(max = 360.dp).padding(top = 8.dp)) {
                    items(rows, key = { it.key }) { pick ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(pick.key); onDismiss() }.padding(vertical = 10.dp)) {
                            Text(pick.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                pick.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        dismiss = DialogAction(stringResource(R.string.cancel), onClick = onDismiss),
    )
}

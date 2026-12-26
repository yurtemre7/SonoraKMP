package de.yurtemre.sonora.ui.screens.settings.appearance

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.model.CardsLook
import de.yurtemre.sonora.shared.model.HomeCard
import de.yurtemre.sonora.shared.model.HomePart
import de.yurtemre.sonora.shared.model.HomePartState
import de.yurtemre.sonora.shared.model.HomeParts
import de.yurtemre.sonora.shared.model.HomePrefs
import de.yurtemre.sonora.shared.model.HomeSentence
import de.yurtemre.sonora.shared.model.HomeShelf
import de.yurtemre.sonora.shared.model.HomeStyle
import de.yurtemre.sonora.shared.model.SpineWidth
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeMiniature
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeNameDialog
import de.yurtemre.sonora.ui.screens.home.dashboard.descriptionRes
import de.yurtemre.sonora.ui.screens.home.dashboard.homeDashboardViewModel
import de.yurtemre.sonora.ui.screens.home.dashboard.labelRes
import de.yurtemre.sonora.ui.screens.home.dashboard.rememberWeeklySongs
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.shelfLabel
import de.yurtemre.sonora.ui.screens.settings.SegmentedRow
import de.yurtemre.sonora.ui.screens.settings.SettingsGroupScope
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import de.yurtemre.sonora.ui.screens.settings.settingsHeader
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ReorderableLazyListState
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Change Home: pick a style (the pictures are the user's own Home in each), then set up the picked one:
 * its look, and its parts in the order they want, without those they do not use. Everything applies at once.
 */
@Composable
fun SettingsHomeLayoutRoute(onBack: () -> Unit) {
    val repo: SettingsRepository = koinInject()
    val settings by remember(repo) { repo.settings }.collectAsStateWithLifecycle(null)
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val s = settings ?: return SettingsScaffold(stringResource(R.string.home_layout_title), onBack) { }
    val prefs = s.home
    val style = prefs.style ?: HomeStyle.Shelf
    val userName = s.userName.trim().takeUnless { Placeholders.isDefaultUserName(it) } ?: stringResource(R.string.default_user_name)
    var renaming by rememberSaveable { mutableStateOf(false) }

    fun save(parts: List<HomePartState<HomePart>>) = scope.launch {
        // Which of them it is follows from the parts themselves.
        when (parts.firstOrNull()?.part) {
            is HomeCard -> repo.setHomeCards(parts.map { HomePartState(it.part as HomeCard, it.visible) })
            is HomeShelf -> repo.setHomeShelves(parts.map { HomePartState(it.part as HomeShelf, it.visible) })
            is HomeSentence -> repo.setHomeSentences(parts.map { HomePartState(it.part as HomeSentence, it.visible) })
        }
    }
    val stored: List<HomePartState<HomePart>> = when (style) {
        HomeStyle.Cards -> prefs.cards.map { HomePartState(it.part, it.visible) }
        HomeStyle.Shelf -> prefs.shelves.map { HomePartState(it.part, it.visible) }
        HomeStyle.Page -> prefs.sentences.map { HomePartState(it.part, it.visible) }
        // These two are one thing each, there is nothing to put in order.
        HomeStyle.Day, HomeStyle.Jukebox -> emptyList()
    }
    // A local copy so a drag is smooth; it is saved when the drag ends and follows the stored value otherwise.
    var parts by remember(style) { mutableStateOf(stored) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(stored) { if (!dragging) parts = stored }
    fun change(next: List<HomePartState<HomePart>>) { parts = next; save(next) }

    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val a = parts.indexOfFirst { it.part.key == from.key }
        val b = parts.indexOfFirst { it.part.key == to.key }
        if (a < 0 || b < 0) return@rememberReorderableLazyListState
        dragging = true
        parts = parts.toMutableList().apply { add(b, removeAt(a)) }
        haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }
    LaunchedEffect(reorder.isAnyItemDragging) {
        if (!reorder.isAnyItemDragging && dragging) { dragging = false; save(parts) }
    }

    fun SettingsGroupScope.covers() = row("covers") {
        SwitchRow(
            stringResource(R.string.home_look_covers), prefs.spineCoverColours, { scope.launch { repo.setHomeSpineCoverColours(it) } },
            subtitle = stringResource(R.string.home_look_covers_subtitle),
        )
    }

    SettingsScaffold(stringResource(R.string.home_layout_title), onBack, listState = listState) {
        item(key = "styles") { StylePicker(style, prefs, userName) { scope.launch { repo.setHomeStyle(it) } } }
        when (style) {
            HomeStyle.Cards -> settingsGroup("look", { stringResource(R.string.home_look_header) }) {
                row("name") { SettingsRow(stringResource(R.string.settings_name), subtitle = userName, onClick = { renaming = true }) }
                row("cards_look") {
                    SegmentedRow(
                        stringResource(R.string.home_cards_look), CardsLook.entries, prefs.cardsLook, { stringResource(it.labelRes) },
                        { scope.launch { repo.setHomeCardsLook(it) } },
                    )
                }
                // The other two looks are quiet: they have no colours of their own.
                if (prefs.cardsLook == CardsLook.Mixed) covers()
                row("cards_daily") {
                    SwitchRow(
                        stringResource(R.string.home_cards_daily), prefs.cardsDaily, { scope.launch { repo.setHomeCardsDaily(it) } },
                        subtitle = stringResource(R.string.home_cards_daily_subtitle),
                    )
                }
            }
            HomeStyle.Shelf -> settingsGroup("look", { stringResource(R.string.home_look_header) }, { stringResource(R.string.home_look_records_note) }) {
                row("shelf_name") {
                    SettingsRow(
                        stringResource(R.string.home_shelf_name), subtitle = prefs.shelfName.ifBlank { stringResource(R.string.home_shelf_title) },
                        onClick = { renaming = true },
                    )
                }
                row("lying") {
                    SegmentedRow(
                        stringResource(R.string.home_look_records), listOf(false, true), prefs.shelfLying,
                        { stringResource(if (it) R.string.home_look_lying else R.string.home_look_standing) }, { scope.launch { repo.setHomeShelfLying(it) } },
                    )
                }
                row("width") {
                    SegmentedRow(
                        stringResource(R.string.home_look_width), SpineWidth.entries, prefs.spineWidth, { stringResource(it.labelRes) },
                        { scope.launch { repo.setHomeSpineWidth(it) } },
                    )
                }
                covers()
            }
            HomeStyle.Day -> settingsGroup("look", { stringResource(R.string.home_look_header) }) {
                row("later") {
                    SwitchRow(
                        stringResource(R.string.home_day_later), prefs.dayLater, { scope.launch { repo.setHomeDayLater(it) } },
                        subtitle = stringResource(R.string.home_day_later_subtitle),
                    )
                }
                covers()
            }
            HomeStyle.Jukebox -> settingsGroup("look", { stringResource(R.string.home_look_header) }) {
                row("jukebox_name") {
                    SettingsRow(
                        stringResource(R.string.home_jukebox_name), subtitle = prefs.jukeboxName.ifBlank { stringResource(R.string.home_jukebox_title) },
                        onClick = { renaming = true },
                    )
                }
                row("places") {
                    SegmentedRow(
                        stringResource(R.string.home_jukebox_places), listOf(false, true), prefs.jukeboxTwenty, { if (it) "20" else "10" },
                        { scope.launch { repo.setHomeJukeboxTwenty(it) } },
                    )
                }
                row("keys") {
                    SwitchRow(
                        stringResource(R.string.home_jukebox_keys), prefs.jukeboxKeys, { scope.launch { repo.setHomeJukeboxKeys(it) } },
                        subtitle = stringResource(R.string.home_jukebox_keys_subtitle),
                    )
                }
                covers()
                row("restock") {
                    SettingsRow(
                        stringResource(R.string.home_jukebox_restock), subtitle = stringResource(R.string.home_jukebox_restock_subtitle),
                        // Home fills an empty box the next time it is shown; the picture above shows it already.
                        onClick = { scope.launch { repo.setHomeJukebox(emptyList()) } },
                    )
                }
            }
            HomeStyle.Page -> settingsGroup("look", { stringResource(R.string.home_look_header) }) {
                row("name") { SettingsRow(stringResource(R.string.settings_name), subtitle = userName, onClick = { renaming = true }) }
                row("large") {
                    SwitchRow(
                        stringResource(R.string.home_look_large), prefs.pageLarge, { scope.launch { repo.setHomePageLarge(it) } },
                        subtitle = stringResource(R.string.home_look_large_subtitle),
                    )
                }
            }
        }
        if (parts.isEmpty()) return@SettingsScaffold
        val (title, note) = when (style) {
            HomeStyle.Cards -> R.string.home_parts_cards to R.string.home_parts_cards_note
            HomeStyle.Shelf -> R.string.home_parts_shelves to R.string.home_parts_shelves_note
            else -> R.string.home_parts_sentences to R.string.home_parts_sentences_note
        }
        settingsHeader("parts") { stringResource(title) }
        itemsIndexed(parts, key = { _, it -> it.part.key }) { index, state ->
            PartRow(
                state, reorder,
                onVisible = { on -> change(parts.toMutableList().apply { set(index, state.copy(visible = on)) }) },
                onUp = if (index > 0) ({ change(parts.toMutableList().apply { add(index - 1, removeAt(index)) }) }) else null,
                onDown = if (index < parts.lastIndex) ({ change(parts.toMutableList().apply { add(index + 1, removeAt(index)) }) }) else null,
            )
        }
        item(key = "parts_note") {
            SettingsNote(stringResource(note), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        item(key = "reset") {
            TextButton(
                onClick = {
                    val all: List<HomePart> = when (style) { HomeStyle.Cards -> HomeCard.entries; HomeStyle.Shelf -> HomeShelf.entries; else -> HomeSentence.entries }
                    change(HomeParts.default(all))
                },
                modifier = Modifier.padding(horizontal = 8.dp),
            ) { Text(stringResource(R.string.home_layout_reset)) }
        }
    }
    if (renaming) HomeNameDialog(style, userName, prefs, repo, scope) { renaming = false }
}

@Composable
private fun StylePicker(selected: HomeStyle, prefs: HomePrefs, userName: String, onSelect: (HomeStyle) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val vm = homeDashboardViewModel()
    val home by vm.home.collectAsStateWithLifecycle()
    val words by vm.words.collectAsStateWithLifecycle()
    val weekly = rememberWeeklySongs()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        // Wide enough to read, narrow enough that the next one shows at the edge.
        val card = ((maxWidth - 24.dp) / 2.3f).coerceIn(148.dp, 220.dp)
        val row = rememberScrollState()
        val at = HomeStyle.entries.indexOf(selected)
        val step = with(LocalDensity.current) { (card + 12.dp).roundToPx() }
        LaunchedEffect(Unit) { row.scrollTo((step * at - step / 2).coerceAtLeast(0)) }
        Row(Modifier.horizontalScroll(row).padding(horizontal = 16.dp).height(IntrinsicSize.Max).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HomeStyle.entries.forEach { style ->
                val on = style == selected
                Surface(
                    Modifier.width(card).fillMaxHeight().selectable(on, role = Role.RadioButton) { onSelect(style) },
                    shape = MaterialTheme.shapes.large, color = cs.surfaceContainerLow,
                    border = BorderStroke(if (on) 3.dp else 1.dp, if (on) cs.primary else cs.outlineVariant),
                ) {
                    Column(Modifier.padding(12.dp), Arrangement.spacedBy(4.dp)) {
                        home?.takeIf { it.songCount > 0 }?.let { HomeMiniature(style, it, words, weekly, userName, prefs, card - 24.dp) }
                        Text(stringResource(style.labelRes), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleLarge, color = if (on) cs.primary else cs.onSurface)
                        Text(stringResource(style.descriptionRes), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** One part: a tap shows or hides it, the handle moves it; TalkBack gets Move up and Move down. */
@Composable
private fun LazyItemScope.PartRow(
    state: HomePartState<HomePart>, reorder: ReorderableLazyListState, onVisible: (Boolean) -> Unit, onUp: (() -> Unit)?, onDown: (() -> Unit)?,
) {
    val haptics = LocalHapticFeedback.current
    val up = stringResource(R.string.home_layout_move_up)
    val down = stringResource(R.string.home_layout_move_down)
    ReorderableItem(reorder, key = state.part.key) { isDragging ->
        SettingsRow(
            title = stringResource(state.part.labelRes),
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 1.dp)
                .background(
                    if (isDragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow,
                    MaterialTheme.shapes.medium,
                )
                .toggleable(value = state.visible, role = Role.Switch) { on ->
                    haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                    onVisible(on)
                }
                .semantics {
                    customActions = listOfNotNull(
                        onUp?.let { CustomAccessibilityAction(up) { it(); true } }, onDown?.let { CustomAccessibilityAction(down) { it(); true } },
                    )
                },
            trailing = {
                Switch(checked = state.visible, onCheckedChange = null)
                IconButton(onClick = {}, modifier = Modifier.draggableHandle().size(48.dp)) {
                    Icon(Icons.Filled.DragHandle, contentDescription = stringResource(R.string.home_layout_drag_handle))
                }
            },
        )
    }
}

internal val HomePart.labelRes: Int get() = when (this) {
    is HomeShelf -> shelfLabel
    is HomeCard -> cardLabel
    HomeSentence.LeftOff -> R.string.home_part_left_off
    HomeSentence.Words -> R.string.home_part_words
    HomeSentence.UsedToLove -> R.string.home_part_used_to_love
    HomeSentence.OneLeft -> R.string.home_part_one_left
    HomeSentence.ThisHour -> R.string.home_part_this_hour
    HomeSentence.Weekly -> R.string.weekly_mix_title
    HomeSentence.Week -> R.string.home_part_week
    HomeSentence.YearAgo -> R.string.home_page_year_ago_day
    HomeSentence.Lists -> R.string.home_part_lists
    else -> R.string.home_part_library
}

private val HomeCard.cardLabel: Int get() = when (this) {
    HomeCard.LeftOff -> R.string.home_part_left_off
    HomeCard.JumpBack -> R.string.home_jump_back_in
    HomeCard.Glance -> R.string.home_cards_glance
    HomeCard.Week -> R.string.home_part_week
    HomeCard.Favorite -> R.string.home_cards_favorite
    HomeCard.Tiles -> R.string.home_part_library
    HomeCard.Today -> R.string.home_cards_today
    HomeCard.Favorites -> R.string.home_action_favorites
    HomeCard.Recommended -> R.string.home_recommended
    HomeCard.TimeMix -> R.string.home_part_this_hour
    HomeCard.Weekly -> R.string.weekly_mix_title
    HomeCard.NewHere -> R.string.home_shelf_new_here
    HomeCard.YearAgo -> R.string.home_page_year_ago_day
    HomeCard.OneLeft -> R.string.home_part_one_left
    HomeCard.Playlists -> R.string.home_shelf_all_playlists
    HomeCard.DustOff -> R.string.home_dust_off
}

private val CardsLook.labelRes: Int get() = when (this) {
    CardsLook.Mixed -> R.string.home_cards_look_mixed
    CardsLook.Classic -> R.string.home_cards_look_classic
    CardsLook.Compact -> R.string.home_cards_look_compact
}

private val SpineWidth.labelRes: Int get() = when (this) {
    SpineWidth.Length -> R.string.home_look_width_length
    SpineWidth.Plays -> R.string.home_look_width_plays
    SpineWidth.Even -> R.string.home_look_width_even
}

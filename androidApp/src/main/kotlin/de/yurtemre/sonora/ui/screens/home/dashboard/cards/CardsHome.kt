package de.yurtemre.sonora.ui.screens.home.dashboard.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.home.Cards
import de.yurtemre.sonora.shared.model.CardsLook
import de.yurtemre.sonora.shared.model.HomeCard
import de.yurtemre.sonora.shared.model.HomePrefs
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.DevBadge
import de.yurtemre.sonora.ui.components.SonoraInsets
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeActions
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeDock
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeIcons
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeUi
import de.yurtemre.sonora.ui.screens.home.dashboard.LowHeight
import de.yurtemre.sonora.ui.screens.home.dashboard.NowLoaded
import de.yurtemre.sonora.ui.screens.home.greetingRes

/** From this width on two cards that want a whole phone's width stand side by side. */
private val WideWidth = 680.dp
private val Gap = 12.dp

/** How many places a card likes to have; an upright phone has two in a row, a wider window four. */
private fun HomeCard.places(look: CardsLook): Int = when {
    isRowOfCovers(look) -> Cards.WHOLE_ROW
    look != CardsLook.Mixed -> 2
    this in small -> 1
    else -> 2
}

/** Whether the card is covers in a row under a name; the favourites are a list of their own in the mixed look. */
internal fun HomeCard.isRowOfCovers(look: CardsLook): Boolean = when (this) {
    HomeCard.JumpBack, HomeCard.Recommended, HomeCard.NewHere, HomeCard.Playlists, HomeCard.DustOff -> look != CardsLook.Compact
    HomeCard.Favorites -> look == CardsLook.Classic
    else -> false
}

private val small = setOf(HomeCard.Glance, HomeCard.Week, HomeCard.TimeMix, HomeCard.Weekly, HomeCard.YearAgo, HomeCard.OneLeft)

/**
 * The Cards: what the first Home showed and more, each thing on a card of its own. The user decides which cards there are
 * and in which order (or lets the order change every day), and how they are drawn ([CardsLook]).
 */
@Composable
internal fun CardsHome(home: HomeUi, weekly: List<Song>, userName: String, prefs: HomePrefs, now: NowLoaded, actions: HomeActions, modifier: Modifier = Modifier) {
    val look = prefs.cardsLook
    val classic = look == CardsLook.Classic
    val shown = remember(home, weekly, prefs.cards, prefs.cardsDaily) {
        val cards = prefs.cards.filter { it.visible && home.has(it.part, weekly) }.map { it.part }
        if (prefs.cardsDaily) Cards.orderOfTheDay(cards, home.now.date.toEpochDays()) { it.key } else cards
    }
    val large = LocalDensity.current.fontScale >= 1.3f
    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).windowInsetsPadding(SonoraInsets.top)) {
        val low = maxHeight < LowHeight
        val wide = maxWidth >= WideWidth
        val room = if (wide) 4 else 2
        // With large text no card is a small one.
        val places = remember(look, room, large) { { card: HomeCard -> card.places(look).coerceIn(if (large) 2 else 1, room) } }
        val rows = remember(shown, places, room) { Cards.rows(shown, room, places) }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).padding(start = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.app_name), Modifier.weight(1f, fill = false).semantics { heading() }, style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (!low) DevBadge()
                }
                if (low) HomeDock(actions, compact = true)
                HomeIcons(actions, search = !classic)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = if (low) 16.dp else 88.dp),
                    verticalArrangement = Arrangement.spacedBy(if (look == CardsLook.Compact) 6.dp else Gap),
                ) {
                    // Always first, so a card that appears on top is seen instead of waiting above the edge.
                    item(key = "top") {
                        Column {
                            Text(
                                stringResource(greetingRes(home.now.hour), userName),
                                Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.settings_name_dialog_title), onClick = actions.rename)
                                    .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 4.dp).wrapContentHeight(),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Light), color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (classic) SearchField(actions.search)
                        }
                    }
                    if (rows.isEmpty()) item(key = "nothing") {
                        Text(stringResource(R.string.home_cards_all_off), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(rows, key = { row -> row.joinToString { it.key } }) { row ->
                        CardRow(row, places, look, home, weekly, prefs, now, actions)
                    }
                }
                if (!low) HomeDock(actions, Modifier.align(Alignment.BottomEnd).padding(16.dp))
            }
        }
    }
}

@Composable
private fun CardRow(row: List<HomeCard>, places: (HomeCard) -> Int, look: CardsLook, home: HomeUi, weekly: List<Song>, prefs: HomePrefs, now: NowLoaded, actions: HomeActions) {
    val single = row.singleOrNull()
    // Covers run out over the edge of the screen, everything else keeps its distance.
    if (single != null && single.isRowOfCovers(look)) return Card(single, true, look, home, weekly, prefs, now, actions, Modifier.fillMaxWidth())
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).then(if (single == null) Modifier.height(IntrinsicSize.Min) else Modifier), Arrangement.spacedBy(Gap)) {
        row.forEach { card ->
            // A small card that is alone in its row has the width of a large one and is drawn like one.
            Card(card, places(card) > 1 || single != null, look, home, weekly, prefs, now, actions, Modifier.weight(places(card).toFloat()).then(if (single == null) Modifier.fillMaxHeight() else Modifier))
        }
    }
}

@Composable
private fun Card(card: HomeCard, wide: Boolean, look: CardsLook, home: HomeUi, weekly: List<Song>, prefs: HomePrefs, now: NowLoaded, actions: HomeActions, modifier: Modifier) {
    if (card == HomeCard.Tiles) return LibraryTiles(look, actions, modifier)
    val info = cardInfo(card, home, weekly, now, actions) ?: return
    when (look) {
        CardsLook.Mixed -> MixedCard(card, info, home, wide, prefs, modifier)
        CardsLook.Classic -> ClassicCard(card, info, modifier)
        CardsLook.Compact -> CompactCard(info, modifier)
    }
}

/** Looks like the field of the search it opens. */
@Composable
private fun SearchField(onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp), shape = CircleShape, color = cs.surfaceContainerHigh) {
        Row(Modifier.clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, null, tint = cs.onSurfaceVariant)
            Text(stringResource(R.string.home_search_cta), style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
        }
    }
}

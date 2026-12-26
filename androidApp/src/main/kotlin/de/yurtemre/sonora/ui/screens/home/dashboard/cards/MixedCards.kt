package de.yurtemre.sonora.ui.screens.home.dashboard.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.shared.home.PageFacts
import de.yurtemre.sonora.shared.model.CardsLook
import de.yurtemre.sonora.shared.model.HomeCard
import de.yurtemre.sonora.shared.model.HomePrefs
import de.yurtemre.sonora.ui.format.DateFormats
import de.yurtemre.sonora.ui.format.currentLocale
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeUi
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.SpineColors
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.colorsOf
import de.yurtemre.sonora.ui.theme.LocalSleeveExtras
import de.yurtemre.sonora.ui.theme.SleeveShape
import de.yurtemre.sonora.ui.theme.sleeveStyle
import de.yurtemre.sonora.ui.theme.tabular
import java.time.format.TextStyle as NameStyle
import kotlinx.datetime.toJavaLocalDate

private val Huge: TextStyle = sleeveStyle(34, 36, 800, 75f)
private val Big: TextStyle = sleeveStyle(24, 27, 700, 80f)
private val Label: TextStyle = sleeveStyle(14, 18, 600)
private val Line: TextStyle = sleeveStyle(14, 20, 400).tabular()
private val Number: TextStyle = sleeveStyle(18, 24, 800, 75f).tabular()

/** [CardsLook.Mixed]: every kind of card has its own shape, so Home is known by sight and not only by reading. */
@Composable
internal fun MixedCard(card: HomeCard, info: CardInfo, home: HomeUi, wide: Boolean, prefs: HomePrefs, modifier: Modifier) {
    val large = LocalDensity.current.fontScale >= 1.3f
    when (card) {
        HomeCard.LeftOff -> Hero(info, colorsOf(info.seed, 0, prefs), if (large) 96.dp else 148.dp, modifier)
        HomeCard.Today -> Sleeve(info, colorsOf(info.seed, 3, prefs), if (large) 96.dp else 128.dp, modifier)
        HomeCard.Favorite -> Round(info, modifier)
        HomeCard.TimeMix, HomeCard.Weekly -> Mix(info, colorsOf(null, if (card == HomeCard.TimeMix) 4 else 1, prefs), wide, modifier)
        HomeCard.YearAgo, HomeCard.OneLeft -> Small(info, colorsOf(info.seed, card.ordinal, prefs), wide, modifier)
        HomeCard.Glance -> Numbers(info, modifier)
        HomeCard.Week -> Week(info, home.week ?: return, modifier)
        HomeCard.JumpBack -> Mosaic(info, modifier)
        HomeCard.Favorites -> Ranking(info, modifier)
        HomeCard.Recommended -> Covers(info, 136.dp, modifier)
        HomeCard.NewHere -> Covers(info, 184.dp, modifier)
        HomeCard.Playlists -> Lists(info, prefs, modifier)
        HomeCard.DustOff -> Covers(info, 104.dp, modifier, round = true)
        HomeCard.Tiles -> Unit
    }
}

@Composable
private fun Texts(info: CardInfo, colors: SpineColors, title: TextStyle, modifier: Modifier = Modifier, titleLines: Int = 3) = Column(modifier, Arrangement.spacedBy(2.dp)) {
    info.label?.let { Text(it, style = Label, color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    Text(info.title, Modifier.padding(vertical = 2.dp), style = title, color = colors.ink, maxLines = titleLines, overflow = TextOverflow.Ellipsis)
    info.lines.forEach { Text(it, style = Line, color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}

/**
 * Says [side] when it is asked how high it would like to be: a cover without a picture is subcomposed and must not be
 * asked, but the cards of a row have to agree on a height.
 */
private data class AsksFor(val side: Dp) : LayoutModifier {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = side.roundToPx()
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = side.roundToPx()
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = side.roundToPx()
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = side.roundToPx()
}

/** The largest one: big words on the colour of the cover, the cover itself in the corner. */
@Composable
private fun Hero(info: CardInfo, colors: SpineColors, cover: Dp, modifier: Modifier) = Row(modifier.card(info, colors.fill)) {
    Column(Modifier.weight(1f).heightIn(min = 200.dp).padding(16.dp)) {
        Texts(info, colors, Huge)
        Spacer(Modifier.height(14.dp))
        Spacer(Modifier.weight(1f))
        PlayDot(info, colors.ink, colors.fill, 64.dp)
    }
    info.covers.firstOrNull()?.let { Cover(it, Modifier.align(Alignment.Bottom).size(cover), RoundedCornerShape(topStart = 8.dp)) }
}

/** The cover from edge to edge on the left, like a record held up. */
@Composable
private fun Sleeve(info: CardInfo, colors: SpineColors, cover: Dp, modifier: Modifier) = Row(modifier.card(info, colors.fill).height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
    info.covers.firstOrNull()?.let { Cover(it, Modifier.width(cover).fillMaxHeight().then(AsksFor(cover)), RectangleShape) }
    Texts(info, colors, Big, Modifier.weight(1f).padding(12.dp), titleLines = 2)
    Box(Modifier.padding(end = 12.dp)) { PlayDot(info, colors.ink, colors.fill, 48.dp) }
}

@Composable
private fun plain(): SpineColors = MaterialTheme.colorScheme.let { SpineColors(it.surfaceContainerHigh, it.onSurface) }

/** The favourite song, its cover round like the label of a single. */
@Composable
private fun Round(info: CardInfo, modifier: Modifier) = Row(modifier.card(info, plain().fill).padding(12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    info.covers.firstOrNull()?.let { Cover(it, Modifier.size(88.dp), CircleShape, text = false) }
    Texts(info, plain(), Big, Modifier.weight(1f), titleLines = 2)
    PlayDot(info, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
}

/** A mix: a strip of its covers, then its name. With the whole width the covers stand beside it. */
@Composable
private fun Mix(info: CardInfo, colors: SpineColors, wide: Boolean, modifier: Modifier) {
    if (wide) return Row(modifier.card(info, colors.fill), verticalAlignment = Alignment.CenterVertically) {
        Collage(info.covers, 112.dp, RectangleShape)
        Texts(info, colors, Big, Modifier.weight(1f).padding(12.dp), titleLines = 2)
        Box(Modifier.padding(end = 12.dp)) { PlayDot(info, colors.ink, colors.fill) }
    }
    Column(modifier.card(info, colors.fill)) {
        Row(Modifier.fillMaxWidth().height(56.dp)) { info.covers.forEach { Cover(it, Modifier.weight(1f).fillMaxHeight(), RectangleShape, text = false) } }
        Texts(info, colors, Big, Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp))
        Corner { PlayDot(info, colors.ink, colors.fill) }
    }
}

/** At the bottom of a card in a row, whose neighbour may be higher. */
@Composable
private fun ColumnScope.Corner(content: @Composable () -> Unit) {
    Spacer(Modifier.weight(1f))
    Box(Modifier.align(Alignment.End).padding(12.dp)) { content() }
}

@Composable
private fun Small(info: CardInfo, colors: SpineColors, wide: Boolean, modifier: Modifier) {
    if (wide) return Sleeve(info, colors, 96.dp, modifier)
    Column(modifier.card(info, colors.fill)) {
        Texts(info, colors, Big, Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp))
        Spacer(Modifier.height(8.dp))
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
            info.covers.firstOrNull()?.let { Cover(it, Modifier.size(56.dp), RoundedCornerShape(topEnd = 8.dp)) }
            Box(Modifier.padding(12.dp)) { PlayDot(info, colors.ink, colors.fill) }
        }
    }
}

@Composable
private fun Numbers(info: CardInfo, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val colors = SpineColors(cs.secondaryContainer, cs.onSecondaryContainer)
    Texts(info, colors, Huge, modifier.card(info, colors.fill).heightIn(min = 148.dp).padding(12.dp))
}

/** The last seven days as bars; today is the coloured one. The words above say the same, so the bars are silent. */
@Composable
private fun Week(info: CardInfo, week: PageFacts.Week, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val locale = currentLocale()
    val most = week.perDayMs.max().coerceAtLeast(1)
    Column(modifier.card(info, plain().fill).padding(12.dp)) {
        Texts(info, plain(), Big)
        Spacer(Modifier.height(10.dp))
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }, Arrangement.spacedBy(5.dp), Alignment.Bottom) {
            week.days.forEachIndexed { i, day ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    val color = if (i == week.days.lastIndex) cs.primary else cs.outline
                    Box(Modifier.fillMaxWidth().height((56f * week.perDayMs[i] / most).dp.coerceAtLeast(3.dp)).clip(RoundedCornerShape(3.dp)).background(color))
                    Text(DateFormats.weekdayName(day.toJavaLocalDate().dayOfWeek, locale, NameStyle.NARROW), style = Label, color = cs.onSurfaceVariant, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** The album played last in large, those before it around it. */
@Composable
private fun Mosaic(info: CardInfo, modifier: Modifier) = Column(modifier) {
    CardHeader(info)
    BoxWithConstraints(Modifier.padding(horizontal = 16.dp)) {
        val gap = 6.dp
        // One large cover and two rows of small ones: two by two on a phone, more where there is room.
        val columns = if (maxWidth >= 560.dp) 6 else 4
        val cell = (maxWidth - gap * (columns - 1)) / columns
        val rest = info.tiles.drop(1).take((columns - 2) * 2)
        if (rest.size < (columns - 2) * 2) return@BoxWithConstraints Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            info.tiles.take(columns).forEach { Piece(it, cell) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            Piece(info.tiles.first(), cell * 2 + gap)
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                rest.chunked(columns - 2).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(gap)) { row.forEach { Piece(it, cell) } } }
            }
        }
    }
}

@Composable
private fun Piece(tile: CardTile, size: Dp) = Box(Modifier.size(size).clip(SleeveShape).tile(tile).semantics { contentDescription = tile.title }) {
    tile.cover?.let { Cover(it, Modifier.matchParentSize()) }
}

/** The songs loved last, as a numbered list. */
@Composable
private fun Ranking(info: CardInfo, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.clip(SleeveShape).background(cs.surfaceContainerHigh)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = info.tap).padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(info.title, Modifier.semantics { heading() }, style = LocalSleeveExtras.current.sectionHeader, color = cs.onSurface)
                info.lines.forEach { Text(it, style = Line, color = cs.onSurfaceVariant) }
            }
            PlayDot(info, cs.primary, cs.onPrimary)
        }
        info.tiles.take(4).forEachIndexed { i, tile ->
            Row(Modifier.fillMaxWidth().tile(tile).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text("${i + 1}", Modifier.width(if (LocalDensity.current.fontScale >= 1.3f) 28.dp else 14.dp), style = Number, color = cs.primary, maxLines = 1)
                tile.cover?.let { Cover(it, Modifier.size(44.dp), text = false) }
                Column(Modifier.weight(1f)) {
                    Text(tile.title, style = MaterialTheme.typography.titleSmall, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(tile.subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Covers(info: CardInfo, size: Dp, modifier: Modifier, round: Boolean = false) = Column(modifier) {
    CardHeader(info)
    TileRow(info, size, if (round) CircleShape else SleeveShape)
}

/** Playlists as labels, two under each other, in the colour of the first cover in each. */
@Composable
private fun Lists(info: CardInfo, prefs: HomePrefs, modifier: Modifier) = Column(modifier) {
    CardHeader(info)
    Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(6.dp)) {
        info.tiles.take(6).chunked(2).forEachIndexed { i, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEachIndexed { j, tile ->
                    val colors = colorsOf(tile.seed, i * 2 + j, prefs)
                    Column(Modifier.weight(1f).clip(SleeveShape).background(colors.fill).tile(tile).heightIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(tile.title, style = MaterialTheme.typography.titleMedium, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(tile.subtitle, style = Line, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

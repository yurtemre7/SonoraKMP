package de.yurtemre.sonora.ui.screens.home.dashboard.shelf

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.screens.nowplaying.rotatedBottomToTop
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import de.yurtemre.sonora.ui.theme.sleeveStyle

/** How far a pulled record comes down, into the slab below. */
internal val SpineDrop = 12.dp
internal val SpineGap = 2.dp
private val SpineCorner = 4.dp
private val SpinePad = 12.dp
private val TitleArtistGap = 16.dp
private val MaxTitle = 44.dp

// Two styles for all spines: every size of its own would load the font again.
private val SpineTitle: TextStyle = sleeveStyle(40, 42, 800, 75f)
private val SpineArtist: TextStyle = sleeveStyle(13, 16, 500)

/** The [SpineTitle] at [size], which does not follow the text size setting: large text lays the records down instead. */
@Composable
private fun spineTitle(size: Dp): TextStyle = with(LocalDensity.current) { SpineTitle.copy(fontSize = size.toSp(), lineHeight = (size * 1.06f).toSp()) }

@Composable
private fun spineArtist(): TextStyle = with(LocalDensity.current) { SpineArtist.copy(fontSize = 13.dp.toSp(), lineHeight = 16.dp.toSp()) }

/** The first tap pulls a record out, the next one opens it. */
private fun tapLabel(item: ShelfItem, pulled: Boolean): Int = when {
    !pulled || item.opens == null -> R.string.home_shelf_pull
    item.record != null -> R.string.home_shelf_open_album
    else -> R.string.home_shelf_open_list
}

/** What TalkBack says and does on a spine: pulling out is the tap, playing is an action. */
private fun Modifier.spineSemantics(label: String, pulled: Boolean, tapLabel: String, playLabel: String, onTap: () -> Unit, onMenu: () -> Unit, onPlay: () -> Unit) =
    clearAndSetSemantics {
        contentDescription = label
        selected = pulled
        onClick(tapLabel) { onTap(); true }
        onLongClick { onMenu(); true }
        customActions = listOf(CustomAccessibilityAction(playLabel) { onPlay(); true })
    }

/** A record standing on the shelf, [height] tall. [pulled] lowers it by [SpineDrop] (its parent has that room). */
@Composable
internal fun StandingSpine(
    item: ShelfItem, colors: SpineColors, width: Dp, height: Dp, pulled: Boolean, label: String,
    onTap: () -> Unit, onMenu: () -> Unit, onPlay: () -> Unit, modifier: Modifier = Modifier, drops: Boolean = true,
) {
    val reduce = LocalReduceMotion.current
    val down by animateFloatAsState(
        if (pulled) 1f else 0f,
        if (reduce) snap() else spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium), label = "spine",
    )
    val drop = if (drops) SpineDrop else 0.dp
    val tapLabel = stringResource(tapLabel(item, pulled))
    Box(
        modifier
            .width(width).height(height + drop)
            .drawBehind { spine(colors, height.toPx() + drop.toPx() * down, joined = down.coerceIn(0f, 1f), below = drops) }
            .combinedClickable(onLongClick = onMenu, onClick = onTap)
            .spineSemantics(label, pulled, tapLabel, stringResource(R.string.home_search_play), onTap, onMenu, onPlay)
            .padding(bottom = drop)
            .graphicsLayer { translationY = drop.toPx() * down },
    ) { SpineText(item.title, item.subtitle, colors, width, height) }
}

private fun DrawScope.spine(colors: SpineColors, height: Float, joined: Float, below: Boolean) {
    val r = CornerRadius(SpineCorner.toPx())
    val flat = CornerRadius(SpineCorner.toPx() * (1 - joined))
    // A pulled record loses its corners on the side where it runs into the slab: below it, or to its right.
    val shape = Path().apply {
        addRoundRect(
            RoundRect(
                0f, 0f, size.width, height,
                topLeftCornerRadius = r, topRightCornerRadius = if (below) r else flat,
                bottomRightCornerRadius = flat, bottomLeftCornerRadius = if (below) flat else r,
            ),
        )
    }
    drawPath(shape, colors.fill)
}

/** Title from the bottom up, artist at the top while both fit. */
@Composable
private fun SpineText(title: String, artist: String, colors: SpineColors, width: Dp, height: Dp) {
    val size = (width * 0.68f).coerceAtMost(MaxTitle)
    if (standsUpright(title)) return UprightText(title, artist, colors, size, height)
    val style = spineTitle(size)
    val artistStyle = spineArtist()
    val measurer = rememberTextMeasurer(cacheSize = 2)
    val density = LocalDensity.current
    val (scale, withArtist) = remember(title, artist, height, style, density) {
        with(density) {
            val room = (height - SpinePad * 2).toPx()
            val long = measurer.measure(title, style, softWrap = false, maxLines = 1).size.width.toFloat()
            val fit = if (long > room) (room / long * 0.995f).coerceAtLeast(MIN_SCALE) else 1f
            val rest = room - long * fit - TitleArtistGap.toPx()
            fit to (rest >= measurer.measure(artist, artistStyle, softWrap = false, maxLines = 1).size.width)
        }
    }
    Box(Modifier.fillMaxSize().padding(vertical = SpinePad)) {
        Text(
            title, Modifier.align(Alignment.BottomCenter).rotatedBottomToTop(), color = colors.ink,
            style = if (scale == 1f) style else style.copy(fontSize = style.fontSize * scale), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        )
        if (withArtist) Text(
            artist, Modifier.align(Alignment.TopCenter).rotatedBottomToTop(), color = colors.ink, style = artistStyle, maxLines = 1, softWrap = false,
        )
    }
}

/** A title may shrink to this before it is cut. */
private const val MIN_SCALE = 0.75f

/** One character under the other, from the top. */
@Composable
private fun UprightText(title: String, artist: String, colors: SpineColors, size: Dp, height: Dp) {
    val chars = title.trim()
    val step = minOf(size * 0.95f, (height - SpinePad * 2) / chars.length)
    val small = 15.dp
    val artistChars = artist.trim()
    val withArtist = standsUpright(artistChars) && step * chars.length + TitleArtistGap + small * artistChars.length <= height - SpinePad * 2
    Column(Modifier.fillMaxSize().padding(vertical = SpinePad), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
        UprightColumn(chars, spineTitle(step * 0.94f), step, colors)
        if (withArtist) UprightColumn(artistChars, spineArtist(), small, colors)
    }
}

@Composable
private fun UprightColumn(text: String, style: TextStyle, step: Dp, colors: SpineColors) {
    val line = style.copy(lineHeight = TextUnit.Unspecified, textAlign = TextAlign.Center)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        text.forEach { c ->
            Box(Modifier.height(step), contentAlignment = Alignment.Center) {
                // The long vowel mark runs down in upright writing.
                Text(c.toString(), Modifier.wrapContentHeight(unbounded = true).graphicsLayer { if (c == 'ー') rotationZ = 90f }, color = colors.ink, style = line, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** The last place on a standing shelf: the way to every album or playlist. */
@Composable
internal fun EndSpine(text: String, fill: SpineColors, width: Dp, height: Dp, onClick: () -> Unit) {
    Box(
        Modifier.width(width).height(height).clip(RoundedCornerShape(SpineCorner)).background(fill.fill)
            .combinedClickable(onClick = onClick)
            .clearAndSetSemantics { contentDescription = text; onClick { onClick(); true } }
            .padding(vertical = SpinePad),
    ) {
        val style = with(LocalDensity.current) { SpineArtist.copy(fontSize = 16.dp.toSp(), lineHeight = 20.dp.toSp()) }
        Text(text, Modifier.align(Alignment.BottomCenter).rotatedBottomToTop(), color = fill.ink, style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

private val LyingTitle: TextStyle = sleeveStyle(28, 32, 800, 75f)

/** A record lying on the pile. Its texts follow the text size setting. */
@Composable
internal fun LyingSpine(
    item: ShelfItem, colors: SpineColors, pulled: Boolean, label: String,
    onTap: () -> Unit, onMenu: () -> Unit, onPlay: () -> Unit, modifier: Modifier = Modifier,
) {
    val top = SpineCorner
    val bottom = if (pulled) 0.dp else SpineCorner
    val tapLabel = stringResource(tapLabel(item, pulled))
    Row(
        modifier
            .fillMaxWidth().heightIn(min = 56.dp)
            .clip(RoundedCornerShape(top, top, bottom, bottom)).background(colors.fill)
            .combinedClickable(onLongClick = onMenu, onClick = onTap)
            .spineSemantics(label, pulled, tapLabel, stringResource(R.string.home_search_play), onTap, onMenu, onPlay)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(item.title, Modifier.weight(1f), color = colors.ink, style = LyingTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (LocalDensity.current.fontScale < 1.3f) Text(
            item.subtitle, Modifier.widthIn(max = 120.dp), color = colors.ink, style = SpineArtist, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

package de.yurtemre.sonora.ui.screens.settings.appearance

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.model.PlayerBackdrop
import de.yurtemre.sonora.ui.components.AlbumArt
import de.yurtemre.sonora.ui.components.backdrop.DEMO_COVER
import de.yurtemre.sonora.ui.components.backdrop.PlayerBackdropView
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.theme.SleeveShape
import org.koin.compose.koinInject
import kotlin.math.roundToInt

/*
 * Shared pieces of the style pickers (player style, background): a selectable card that shows a miniature of the
 * real Now Playing area. The miniature is composed at its design size and drawn scaled down, so it uses the real
 * components (and animates) instead of a screenshot.
 */

internal val PREVIEW_CARD_WIDTH = 156.dp
internal val PREVIEW_COVER = 132.dp
internal val PREVIEW_PAD = 12.dp
internal val PREVIEW_WIDTH = 236.dp
internal val PREVIEW_HEIGHT = 208.dp

/** The artwork the previews are drawn over: the current song's, or null (the built-in demo cover) when idle. */
internal data class PreviewArt(val artworkPath: String?, val seed: Color?, val title: String?, val artist: String?) {
    val hasSong: Boolean get() = artworkPath != null || title != null
    /** What [PlayerBackdropView] takes as `artworkPath`. */
    val backdropPath: String get() = artworkPath ?: DEMO_COVER
}

@Composable
internal fun rememberPreviewArt(): PreviewArt {
    val playback = koinInject<PlaybackConnection>()
    val state by playback.player.collectAsStateWithLifecycle()
    val song = state.currentSong
    val title = song?.displayTitle()
    return remember(song?.artworkPath, song?.seedColor, title, song?.artist) {
        PreviewArt(song?.artworkPath, song?.seedColor?.let { Color(it) }, title, song?.artist)
    }
}

/** The real backdrop at design size ([PREVIEW_WIDTH] x [PREVIEW_HEIGHT]) with a still frame, for the pickers. */
@Composable
internal fun PreviewBackdrop(backdrop: PlayerBackdrop, art: PreviewArt, content: @Composable BoxScope.() -> Unit) {
    PlayerBackdropView(
        backdrop = backdrop,
        artworkPath = art.backdropPath,
        seed = art.seed,
        modifier = Modifier.size(PREVIEW_WIDTH, PREVIEW_HEIGHT),
        animate = false,
        content = content,
    )
}

@Composable
internal fun PreviewCard(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    caption: String? = null,
    content: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.width(PREVIEW_CARD_WIDTH).selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        shape = MaterialTheme.shapes.large,
        color = cs.surfaceContainerLow,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) cs.primary else cs.outlineVariant),
    ) {
        Column {
            Box(Modifier.clipToBounds().scaledTo(PREVIEW_WIDTH, PREVIEW_HEIGHT, PREVIEW_CARD_WIDTH)) { content() }
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) cs.primary else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = if (caption == null) 8.dp else 0.dp),
            )
            if (caption != null) {
                Text(
                    caption,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 8.dp),
                )
            }
        }
    }
}

/** The state of a picker's card row: it opens with the [selected] card in view, also once the saved value has loaded. */
@Composable
internal fun rememberPickerRowState(selected: Int): LazyListState {
    val state = rememberLazyListState()
    LaunchedEffect(selected) {
        val shown = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == selected }
        val whole = shown != null && shown.offset >= 0 && shown.offset + shown.size <= state.layoutInfo.viewportEndOffset
        if (!whole) state.scrollToItem(selected)
    }
    return state
}

/** The current song's cover, or a flat stand-in when [artworkPath] is null. */
@Composable
internal fun PreviewCover(modifier: Modifier = Modifier, artworkPath: String? = null) {
    if (artworkPath != null) {
        AlbumArt(artworkPath, "", modifier, shape = SleeveShape, decorative = true)
        return
    }
    val cs = MaterialTheme.colorScheme
    Box(modifier.clip(SleeveShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.MusicNote, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(48.dp))
    }
}

/** A seek bar and three transport dots: just enough to read the miniature as a player. */
@Composable
internal fun PreviewControls(modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(cs.surfaceContainerHighest)) {
            Box(Modifier.fillMaxWidth(0.4f).height(4.dp).background(cs.primary))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(cs.surfaceContainerHighest))
            Box(Modifier.size(22.dp).clip(CircleShape).background(cs.primary))
            Box(Modifier.size(22.dp).clip(CircleShape).background(cs.surfaceContainerHighest))
        }
    }
}

/** Lays the child out at its design size and draws it scaled to [targetWidth]. */
internal fun Modifier.scaledTo(designWidth: Dp, designHeight: Dp, targetWidth: Dp): Modifier = layout { measurable, _ ->
    val k = targetWidth.toPx() / designWidth.toPx()
    val w = designWidth.roundToPx()
    val h = designHeight.roundToPx()
    val placeable = measurable.measure(Constraints.fixed(w, h))
    layout((w * k).roundToInt(), (h * k).roundToInt()) {
        placeable.placeWithLayer(0, 0) {
            scaleX = k
            scaleY = k
            transformOrigin = TransformOrigin(0f, 0f)
        }
    }
}

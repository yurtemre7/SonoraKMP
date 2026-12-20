package de.yurtemre.sonora.ui.screens.nowplaying

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R

/**
 * View switcher (DESIGN §6.7): connected button group Up next | Lyrics | Related; re-tapping returns to the player.
 *
 * Lyrics is a three-state button (D-120): off, lyrics on the cover (a lighter tonal fill, a cover icon, "On cover"),
 * then the full lyrics view (the normal checked fill, "Full lyrics"), then off again. A long press (or the
 * accessibility action) jumps straight to the full view. Without a cover ([hasLyricsCover] false, Minimalist) it has
 * two states, off and full.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ViewSwitcher(
    view: NowPlayingView,
    onViewChange: (NowPlayingView) -> Unit,
    lyrics: LyricsButtonState = LyricsButtonState.of(view, lyricsOnArt = false, hasCover = true),
    hasLyricsCover: Boolean = true,
    onLyricsChange: (LyricsButtonState) -> Unit = { onViewChange(it.view) },
) {
    val res = LocalResources.current
    val items = listOf(NowPlayingView.UpNext, NowPlayingView.Lyrics, NowPlayingView.Related)
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        items.forEachIndexed { i, target ->
            val shapes = when (i) {
                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                items.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
            val base = Modifier.weight(1f).heightIn(min = 48.dp)
            if (target == NowPlayingView.Lyrics) {
                LyricsToggle(lyrics, view, hasLyricsCover, onLyricsChange, shapes, base)
            } else {
                ToggleButton(
                    checked = view == target,
                    onCheckedChange = { onViewChange(if (it) target else NowPlayingView.Player) },
                    shapes = shapes,
                    modifier = base.semantics { role = Role.Tab },
                ) {
                    val (icon, label) = when (target) {
                        NowPlayingView.UpNext -> Icons.AutoMirrored.Filled.QueueMusic to R.string.np_view_up_next
                        else -> Icons.Filled.LibraryMusic to R.string.np_view_related
                    }
                    Icon(icon, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(res.getString(label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Test seam: told each Lyrics label as it is laid out and whether it overflows (ellipsizes). Null in the app. */
internal val LocalLyricsLabelProbe = staticCompositionLocalOf<((label: String, overflows: Boolean) -> Unit)?> { null }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LyricsToggle(
    state: LyricsButtonState,
    view: NowPlayingView,
    hasCover: Boolean,
    onChange: (LyricsButtonState) -> Unit,
    shapes: androidx.compose.material3.ToggleButtonShapes,
    modifier: Modifier,
) {
    val res = LocalResources.current
    val haptics = LocalHapticFeedback.current
    val latestState by rememberUpdatedState(state)
    val latestOnChange by rememberUpdatedState(onChange)
    val toFull = {
        if (latestState != LyricsButtonState.Full) latestOnChange(LyricsButtonState.Full)
    }
    val name = res.getString(R.string.np_view_lyrics)
    val probe = LocalLyricsLabelProbe.current
    // "On cover" uses the app's own tonal container (not OnCoverTheme's, where primaryContainer equals primary), so it
    // stays distinct from the solid "Full" fill over a cover too, and its pair is readable on any cover.
    val scheme = LocalBaseColorScheme.current ?: MaterialTheme.colorScheme
    val colors = if (state == LyricsButtonState.OnCover) {
        ToggleButtonDefaults.colors(
            checkedContainerColor = scheme.primaryContainer,
            checkedContentColor = scheme.onPrimaryContainer,
        )
    } else ToggleButtonDefaults.colors()
    val stateText = res.getString(
        when (state) {
            LyricsButtonState.Off -> R.string.np_state_off
            LyricsButtonState.OnCover -> R.string.np_lyrics_state_on_cover
            LyricsButtonState.Full -> R.string.np_lyrics_state_full
        },
    )
    val fullAction = res.getString(R.string.np_lyrics_action_full)
    ToggleButton(
        checked = state != LyricsButtonState.Off,
        onCheckedChange = { onChange(state.next(view, hasCover)) },
        shapes = shapes,
        colors = colors,
        modifier = modifier
            // Already full: a long press does nothing, so it neither vibrates nor takes the gesture from the button.
            .longPressBeforeClick(enabled = { latestState != LyricsButtonState.Full }) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                toFull()
            }
            // The accessible name is always "Lyrics"; the state alone says off, on the cover or full (the visible
            // label below is hidden from accessibility so it is not read as the name or repeated).
            .semantics {
                role = Role.Tab
                contentDescription = name
                stateDescription = stateText
                if (state != LyricsButtonState.Full) {
                    customActions = listOf(CustomAccessibilityAction(fullAction) { toFull(); true })
                }
            },
    ) {
        Icon(if (state == LyricsButtonState.OnCover) Icons.Filled.Image else Icons.Filled.Lyrics, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        val label = when (state) {
            LyricsButtonState.Off -> R.string.np_view_lyrics
            LyricsButtonState.OnCover -> R.string.np_lyrics_on_cover
            LyricsButtonState.Full -> R.string.np_lyrics_full
        }
        val text = res.getString(label)
        Text(
            text,
            Modifier.clearAndSetSemantics {},
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { probe?.invoke(text, it.hasVisualOverflow) },
        )
    }
}

/**
 * A long press that wins over the button's own click: it watches the gesture in the initial pass (before the button's
 * clickable), and once the long-press timeout passes it calls [onLongPress] and consumes the rest of the gesture, so
 * the button sees its release as cancelled and does not also toggle. A tap or a drag past the touch slop is left alone,
 * and so is the whole gesture while [enabled] is false.
 */
private fun Modifier.longPressBeforeClick(enabled: () -> Boolean, onLongPress: () -> Unit): Modifier = this.then(
    Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var done = false
                while (!done) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                    done = change == null || !change.pressed ||
                        (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                }
            }
            if (ended != null || !enabled()) return@awaitEachGesture
            onLongPress()
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    },
)

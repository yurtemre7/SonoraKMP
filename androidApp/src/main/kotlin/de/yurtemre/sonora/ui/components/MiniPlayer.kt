package de.yurtemre.sonora.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlayerUiState
import de.yurtemre.sonora.playback.api.SleepTimerUiState
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.rounded.Groups
import de.yurtemre.sonora.ui.screens.jam.MiniPlayerControls

/** What a released horizontal swipe on the mini player does. */
internal enum class MiniSwipe { Next, Previous, None }

/**
 * The skip for a horizontal swipe released at offset [dx] with velocity [v] (px, px/s): past [threshold] or faster
 * than [fling] towards a side that can skip. Next wins when both directions qualify (a far drag flung back).
 */
internal fun miniSwipeRelease(dx: Float, v: Float, threshold: Float, fling: Float, canNext: Boolean, canPrev: Boolean): MiniSwipe = when {
    (dx < -threshold || v < -fling) && canNext -> MiniSwipe.Next
    (dx > threshold || v > fling) && canPrev -> MiniSwipe.Previous
    else -> MiniSwipe.None
}

/** How far the song block follows a drag of [dx] from [offset]: a quarter (rubber band) towards a side with no skip. */
internal fun miniSwipeDelta(offset: Float, dx: Float, canNext: Boolean, canPrev: Boolean): Float {
    val next = offset + dx
    val blocked = (next < 0f && !canNext) || (next > 0f && !canPrev)
    return if (blocked) dx * 0.25f else dx
}

/** What a released vertical drag on the mini player does: close it, settle the Now Playing slot, or nothing. */
internal enum class MiniVerticalRelease { Close, Settle, None }

/**
 * A vertical drag of [total] px (down is positive) released at [v] px/s closes the player when it went down past
 * [threshold] or was flung down faster than [fling]; one that went up, or started as an expand, hands the release to
 * the Now Playing slot.
 */
internal fun miniVerticalRelease(total: Float, v: Float, threshold: Float, fling: Float, startedExpand: Boolean): MiniVerticalRelease = when {
    total > threshold || (total > 0f && v > fling) -> MiniVerticalRelease.Close
    total < 0f || startedExpand -> MiniVerticalRelease.Settle
    else -> MiniVerticalRelease.None
}

/**
 * Mini player (DESIGN §6.4, SPEC UI-15): flat surfaceContainerHigh bar with a 2dp Cobalt progress line on top.
 * Gestures (P5-25): dragging up hands the finger to the Now Playing slot ([onExpandDrag] / [onExpandDragStopped]),
 * so the overlay rises with it; dragging down past the threshold closes the player; swiping left/right slides
 * the bar with the finger and skips on release. [expandProgress] fades the bar while Now Playing covers it.
 */
@Composable
fun MiniPlayer(
    state: PlayerUiState,
    progress: () -> Float,
    onOpen: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    expandProgress: () -> Float = { 0f },
    onExpandDrag: (Float) -> Unit = {},
    onExpandDragStopped: (Float) -> Unit = {},
    sleepTimer: SleepTimerUiState = SleepTimerUiState.Inactive,
    onSleepTimerClick: () -> Unit = onOpen,
    controls: MiniPlayerControls = MiniPlayerControls(),
) {
    val song = state.currentSong ?: return
    val density = LocalDensity.current
    val threshold = with(density) { 56.dp.toPx() }
    val fling = with(density) { 800.dp.toPx() }
    val reduce = LocalReduceMotion.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val cbNext by rememberUpdatedState(onNext)
    val cbPrev by rememberUpdatedState(onPrevious)
    val cbClose by rememberUpdatedState(onClose)
    val cbDrag by rememberUpdatedState(onExpandDrag)
    val cbDragStop by rememberUpdatedState(onExpandDragStopped)
    // A Jam guest's controls follow the host's permissions (miniPlayerControls), like the full player's.
    val canNext by rememberUpdatedState(controls.canSkipNext(state.hasNext))
    val canPrev by rememberUpdatedState(controls.canSkipPrevious(state.hasPrevious))
    val canPlayPause by rememberUpdatedState(controls.showPlayPause)
    val offsetX = remember { Animatable(0f) }
    var closeDrag by remember { mutableFloatStateOf(0f) }
    var verticalTotal by remember { mutableFloatStateOf(0f) }
    var dragStartedExpand by remember { mutableStateOf(false) }
    var width by remember { mutableFloatStateOf(1f) }
    /** +1 = next (content enters from the end), −1 = previous. */
    var direction by remember { mutableStateOf(1) }
    val spring = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val slideSpec = MaterialTheme.motionScheme.fastSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    val primary = MaterialTheme.colorScheme.primary
    val desc = stringResource(R.string.miniplayer_description, song.displayTitle(), displayArtist(song.artist))
    val prevLabel = stringResource(R.string.miniplayer_action_previous)
    val closeLabel = stringResource(R.string.miniplayer_action_close)
    val openLabel = stringResource(R.string.miniplayer_open)
    val playPauseLabel = stringResource(if (state.isPlaying) R.string.a11y_action_pause else R.string.a11y_action_play)
    val nextLabel = stringResource(R.string.a11y_action_next)
    val cbToggle by rememberUpdatedState(onTogglePlay)

    /** Song the horizontal offset belongs to: after a committed swipe only the outgoing song keeps flying out. */
    var draggedId by remember { mutableStateOf(song.id) }
    val currentId by rememberUpdatedState(song.id)
    /** The last change came from a swipe: the outgoing content moves with [offsetX] instead of its own slide. */
    var swiped by remember { mutableStateOf(false) }

    val horizontal = rememberDraggableState { dx ->
        val step = miniSwipeDelta(offsetX.value, dx, canNext, canPrev)
        scope.launch { offsetX.snapTo(offsetX.value + step) }
    }
    val vertical = rememberDraggableState { dy ->
        verticalTotal += dy
        if (verticalTotal < 0f) {
            closeDrag = 0f
            dragStartedExpand = true
            cbDrag(dy)
        } else {
            if (dragStartedExpand && expandProgress() > 0f) cbDrag(dy)
            if (!reduce) closeDrag = verticalTotal * 0.5f
        }
    }

    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp) // grows with large text
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .graphicsLayer {
                val p = expandProgress()
                alpha = (1f - p * 2f).coerceIn(0f, 1f)
                translationY = closeDrag
            }
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .drawBehind {
                val h = 2.dp.toPx()
                drawRect(primary, Offset.Zero, Size(size.width * progress().coerceIn(0f, 1f), h))
            }
            .draggable(
                state = vertical,
                orientation = Orientation.Vertical,
                onDragStarted = {
                    verticalTotal = 0f
                    dragStartedExpand = false
                },
                onDragStopped = { v ->
                    when (miniVerticalRelease(verticalTotal, v, threshold, fling, dragStartedExpand)) {
                        MiniVerticalRelease.Close -> {
                            if (dragStartedExpand) cbDragStop(v.coerceAtLeast(0f))
                            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                            cbClose()
                        }
                        MiniVerticalRelease.Settle -> cbDragStop(v)
                        MiniVerticalRelease.None -> Unit
                    }
                    closeDrag = 0f
                    verticalTotal = 0f
                    dragStartedExpand = false
                },
            )
            .draggable(
                state = horizontal,
                orientation = Orientation.Horizontal,
                onDragStarted = {
                    if (draggedId != currentId) { draggedId = currentId; offsetX.snapTo(0f) }
                },
                onDragStopped = { v ->
                    val release = miniSwipeRelease(offsetX.value, v, threshold, fling, canNext, canPrev)
                    val goNext = release == MiniSwipe.Next
                    if (release != MiniSwipe.None) {
                        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        direction = if (goNext) 1 else -1
                        swiped = true
                        if (goNext) cbNext() else cbPrev()
                        // The dragged song leaves in the swipe direction; the new one slides in on its own.
                        offsetX.animateTo(if (goNext) -width else width, spring, initialVelocity = v)
                        swiped = false
                        if (currentId == draggedId) offsetX.animateTo(0f, spring) // skip didn't happen
                        else { draggedId = currentId; offsetX.snapTo(0f) }
                    } else {
                        offsetX.animateTo(0f, spring, initialVelocity = v)
                    }
                },
            )
            .clickable(onClickLabel = openLabel, onClick = onOpen)
            .semantics(mergeDescendants = false) {
                contentDescription = desc
                customActions = listOfNotNull(
                    CustomAccessibilityAction(playPauseLabel) { cbToggle(); true }.takeIf { canPlayPause },
                    CustomAccessibilityAction(nextLabel) { if (canNext) { cbNext(); true } else false }.takeIf { canNext },
                    CustomAccessibilityAction(prevLabel) { cbPrev(); true }.takeIf { canPrev },
                    CustomAccessibilityAction(closeLabel) { cbClose(); true },
                )
            }
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Only the song block follows the horizontal finger; the controls stay put under the thumb.
        AnimatedContent(
            targetState = song,
            contentKey = { it.id },
            modifier = Modifier.weight(1f).clipToBounds(),
            transitionSpec = {
                if (reduce) return@AnimatedContent fadeIn(snap()) togetherWith fadeOut(snap())
                val d = direction
                val enter = slideInHorizontally(slideSpec) { it / 3 * d } + fadeIn()
                // After a swipe the outgoing song is already moving with the finger's offset.
                val exit = if (swiped) fadeOut() else slideOutHorizontally(slideSpec) { -it / 3 * d } + fadeOut()
                enter togetherWith exit
            },
            label = "mini-song",
        ) { s ->
            Row(
                Modifier.graphicsLayer {
                    if (s.id != draggedId) return@graphicsLayer
                    translationX = offsetX.value
                    alpha = 1f - (abs(offsetX.value) / width).coerceIn(0f, 0.6f)
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AlbumArt(s.artworkPath, s.title, Modifier.size(44.dp), decorative = true, artist = s.artist)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.displayTitle(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        displayArtist(s.artist),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (controls.showSleepTimer) SleepTimerBadge(sleepTimer, onClick = onSleepTimerClick, modifier = Modifier.padding(start = 6.dp))
        if (controls.hostOnlyHint) {
            val hint = stringResource(R.string.jam_guest_controls_host_only)
            Box(Modifier.size(48.dp).semantics { contentDescription = hint }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Groups, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (controls.showPlayPause) {
            PulseButton(state.isPlaying, onTogglePlay, Modifier.padding(horizontal = 4.dp), size = 48.dp, isCompleted = state.isCompleted && !controls.skipAlwaysEnabled)
        }
        if (controls.showSkip) {
            IconButton(onClick = { direction = 1; onNext() }, enabled = controls.canSkipNext(state.hasNext), modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.SkipNext, stringResource(R.string.miniplayer_next))
            }
        }
    }
}

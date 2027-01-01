package de.yurtemre.sonora.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.DurationFormat
import de.yurtemre.sonora.shared.library.notes.LinerNotes
import de.yurtemre.sonora.shared.library.notes.NoteTick
import de.yurtemre.sonora.shared.model.SeekbarStyle
import de.yurtemre.sonora.shared.model.SongMoment
import de.yurtemre.sonora.shared.model.Waveform
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import de.yurtemre.sonora.ui.theme.tabular

/** Gap between the active wave and the inactive track; the 4 dp thumb sits centred in it. */
private val ThumbGap = 14.dp
private val ThumbSize = DpSize(4.dp, 36.dp)
/** A little taller, so that the marks of the moments stay clear of the bars. */
private val WaveformHeight = 44.dp
private const val HAPTIC_SEGMENTS = 20

/** The indicator takes 500 ms to flatten its wave. */
private const val WAVE_SETTLE_MS = 600L

/**
 * M3 Expressive seek bar (DESIGN §6.2, P5-24): a real [Slider] with the expressive bar thumb (narrows while
 * pressed/dragged) whose track is the M3 [LinearWavyProgressIndicator] — wavy while playing, flat when paused or
 * dragging (or always flat with [SeekbarStyle.Flat], which animates nothing) — with the expressive thumb gap and an end stop indicator. Drag is local (haptic tick per 5 %),
 * [onSeek] fires once on release; elapsed / −remaining in tabular figures underneath.
 *
 * [markers] (liner notes, D-94) are drawn as tiny ticks in a strip above the bar; a tap or long press on the strip
 * reports the nearest tick's note id through [onMarkerClick]. The strip exists only when there are markers.
 *
 * [moments] (D-167, positions as in [positionMs]) are marked along the upper edge of the track, and the next one is named
 * between the two times; a tap on it calls [onMoments]. [waveform] gives the bars of [SeekbarStyle.Waveform]; without it,
 * for a song that was not analysed yet, that style is the flat one.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WavySeekBar(
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    style: SeekbarStyle = LocalDisplayPrefs.current.seekbarStyle,
    markers: List<NoteTick> = emptyList(),
    onMarkerClick: (Long) -> Unit = {},
    loopRange: Pair<Float, Float?>? = null,
    moments: List<SongMoment> = emptyList(),
    onMoments: () -> Unit = {},
    noMoments: String? = null,
    waveform: ((Int) -> Waveform?)? = null,
) {
    val flat = style != SeekbarStyle.Wavy
    val bars = waveform.takeIf { style == SeekbarStyle.Waveform }
    val reduceMotion = LocalReduceMotion.current || flat
    val haptics = LocalHapticFeedback.current
    val duration = durationMs.coerceAtLeast(0)
    val liveFraction = if (duration > 0) (positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val dragged by interaction.collectIsDraggedAsState()
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var lastSegment by remember { mutableIntStateOf(-1) }
    val onSeekLatest by rememberUpdatedState(onSeek)
    val durationLatest by rememberUpdatedState(duration)

    val sliderState = remember { SliderState(value = liveFraction) }
    SideEffect { if (dragFraction == null) sliderState.value = liveFraction }
    val onValueChange: (Float) -> Unit = { v ->
        val seg = (v * HAPTIC_SEGMENTS).toInt()
        if (dragFraction != null && seg != lastSegment) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
        lastSegment = seg
        dragFraction = v
        sliderState.value = v
    }
    val onValueChangeFinished: () -> Unit = {
        dragFraction?.let { onSeekLatest((it * durationLatest).toLong()) }
        haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
        // The dragged value stays until the next live tick, so the thumb never jumps back.
    }
    LaunchedEffect(liveFraction) { if (!pressed && !dragged) dragFraction = null }

    val fraction = dragFraction ?: liveFraction
    val shownMs = (fraction * duration).toLong()
    val elapsed = DurationFormat.position(shownMs)
    val total = DurationFormat.position(duration)
    val remaining = DurationFormat.position(duration - shownMs)
    val label = stringResource(R.string.seek_bar_label)
    val state = stringResource(R.string.seek_bar_state, elapsed, total)
    val remainingLabel = stringResource(R.string.seek_bar_remaining, remaining)
    val colors = SliderDefaults.colors(
        thumbColor = MaterialTheme.colorScheme.primary,
        activeTrackColor = MaterialTheme.colorScheme.primary,
        // Not secondaryContainer: in Sleeve that is Label yellow, reserved for small fills (DESIGN §2).
        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    )
    val loopColor = MaterialTheme.colorScheme.tertiary
    val active = pressed || dragged
    val waving = isPlaying && !active && !reduceMotion
    // The indicator moves its wave, and wakes up for every frame, even at amplitude 0: stop it once the wave has gone flat.
    var waveMoves by remember { mutableStateOf(waving) }
    LaunchedEffect(waving) {
        if (!waving) delay(WAVE_SETTLE_MS)
        waveMoves = waving
    }
    val density = LocalDensity.current
    val inset = with(density) { ThumbSize.width.toPx() / 2 }
    val waveformRestCore = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val gapPx = with(density) { ThumbGap.roundToPx() }
    val stroke = remember(density) { Stroke(width = with(density) { 5.dp.toPx() }, cap = StrokeCap.Round) }

    Column(modifier.fillMaxWidth()) {
        if (markers.isNotEmpty()) NoteTickStrip(markers, duration, onMarkerClick)
        Slider(
            state = sliderState,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            enabled = duration > 0,
            interactionSource = interaction,
            colors = colors,
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = label
                    stateDescription = state
                },
            thumb = { s: SliderState ->
                SliderDefaults.Thumb(interactionSource = interaction, colors = colors, enabled = duration > 0, thumbSize = ThumbSize)
            },
            track = { s: SliderState ->
                Box(Modifier.fillMaxWidth().height(if (bars != null) WaveformHeight else ThumbSize.height).clipToBounds(), contentAlignment = Alignment.CenterStart) {
                    if (bars != null) WaveformTrack(
                        waveform = bars, progress = { s.value }, inset = inset, played = colors.activeTrackColor,
                        rest = colors.inactiveTrackColor, restCore = waveformRestCore,
                    ) else LinearWavyProgressIndicator(
                        progress = { s.value },
                        // The indicator puts its gap after the active end; shifting it by half a gap centres
                        // the gap on the thumb for every value.
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(16.dp)
                            .layout { m, c ->
                                val p = m.measure(c)
                                layout(p.width, p.height) { p.place(-gapPx / 2, 0) }
                            },
                        color = colors.activeTrackColor,
                        trackColor = colors.inactiveTrackColor,
                        stroke = stroke,
                        trackStroke = stroke,
                        gapSize = ThumbGap,
                        stopSize = SliderDefaults.TrackStopIndicatorSize,
                        amplitude = { if (waving) 1f else 0f },
                        wavelength = WavyProgressIndicatorDefaults.LinearDeterminateWavelength,
                        waveSpeed = if (reduceMotion || !waving && !waveMoves) 0.dp else WavyProgressIndicatorDefaults.LinearDeterminateWavelength / 2,
                    )
                    if (moments.isNotEmpty()) MomentMarks(moments, duration, inset)
                    if (loopRange != null) {
                        Canvas(Modifier.fillMaxWidth().height(ThumbSize.height)) {
                            val inset = ThumbSize.width.toPx() / 2f
                            val usable = (size.width - 2f * inset).coerceAtLeast(1f)
                            val ax = inset + loopRange.first.coerceIn(0f, 1f) * usable
                            val bx = loopRange.second?.let { inset + it.coerceIn(0f, 1f) * usable }
                            val pinW = 2.5.dp.toPx()
                            val pinH = 22.dp.toPx()
                            val pinTop = (size.height - pinH) / 2f
                            if (bx != null && bx > ax) {
                                val bandH = 12.dp.toPx()
                                drawRoundRect(
                                    color = loopColor.copy(alpha = 0.25f),
                                    topLeft = Offset(ax, (size.height - bandH) / 2f),
                                    size = androidx.compose.ui.geometry.Size(bx - ax, bandH),
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(bandH / 2f),
                                )
                                drawRoundRect(
                                    color = loopColor,
                                    topLeft = Offset(bx - pinW / 2f, pinTop),
                                    size = androidx.compose.ui.geometry.Size(pinW, pinH),
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(pinW / 2f),
                                )
                            }
                            drawRoundRect(
                                color = loopColor,
                                topLeft = Offset(ax - pinW / 2f, pinTop),
                                size = androidx.compose.ui.geometry.Size(pinW, pinH),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(pinW / 2f),
                            )
                        }
                    }
                }
            },
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            val style = MaterialTheme.typography.labelLarge.tabular()
            Text(
                elapsed,
                style = style,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val moment = momentToShow(moments, shownMs)
                if (moment != null) MomentLabel(moment, onMoments)
                else if (noMoments != null) MomentLabel(noMoments, onMoments)
            }
            Text(
                "-$remaining",
                style = style,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { contentDescription = remainingLabel },
            )
        }
    }
}

private val TickStripHeight = 20.dp
private val TickTapSlop = 24.dp

/** Tiny ticks at the liner-note positions; tap or long press on the strip opens the nearest note. */
@Composable
private fun NoteTickStrip(markers: List<NoteTick>, durationMs: Long, onClick: (Long) -> Unit) {
    val color = MaterialTheme.colorScheme.tertiary
    val latest by rememberUpdatedState(markers)
    val onClickLatest by rememberUpdatedState(onClick)
    val description = stringResource(R.string.notes_ticks_description, markers.size)
    val res = LocalResources.current
    val actions = markers.map { tick ->
        val at = DurationFormat.position((tick.fraction * durationMs).toLong())
        CustomAccessibilityAction(res.getString(R.string.notes_tick_title, at)) {
            onClickLatest(tick.noteId)
            true
        }
    }
    val density = LocalDensity.current
    val slop = with(density) { TickTapSlop.toPx() }
    val inset = with(density) { ThumbSize.width.toPx() / 2 }
    fun hit(at: Offset, width: Float) {
        val usable = (width - 2 * inset).coerceAtLeast(1f)
        val tick = LinerNotes.nearestTick(latest, ((at.x - inset) / usable).coerceIn(0f, 1f), usable, slop)
        if (tick != null) onClickLatest(tick.noteId)
    }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(TickStripHeight)
            .semantics {
                contentDescription = description
                customActions = actions
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { hit(it, size.width.toFloat()) },
                    onLongPress = { hit(it, size.width.toFloat()) },
                )
            },
    ) {
        val usable = size.width - 2 * inset
        val w = 2.dp.toPx()
        val h = 10.dp.toPx()
        val top = (size.height - h) / 2
        markers.forEach { t ->
            val x = inset + t.fraction * usable
            drawRoundRect(
                color = color,
                topLeft = Offset(x - w / 2, top),
                size = androidx.compose.ui.geometry.Size(w, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2),
            )
        }
    }
}

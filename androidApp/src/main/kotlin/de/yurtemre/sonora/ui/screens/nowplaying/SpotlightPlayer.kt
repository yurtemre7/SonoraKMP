package de.yurtemre.sonora.ui.screens.nowplaying

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Seconds for one full Ken Burns loop (zoom in, drift, zoom out, drift back). */
private const val DRIFT_PERIOD_S = 26f
private const val DRIFT_SCALE_MIN = 1.08f
private const val DRIFT_SCALE_MAX = 1.15f
private const val AUTO_HIDE_MS = 4_000L

/** Alpha of the theme-surface vignette at the corners. */
private const val VIGNETTE_ALPHA = 0.6f

/**
 * Spotlight cover: a slow Ken Burns drift (scale 1.08 to 1.15 with a small translation, one loop in about 26 s) that
 * only advances while [isPlaying] and holds its frame when paused. Under reduce motion the cover is still. A radial
 * vignette of the theme surface colour fades the edges and a bottom gradient sits under the controls.
 */
@Composable
internal fun SpotlightLayer(song: Song, isPlaying: Boolean, scrims: CoverScrims) {
    val reduceMotion = LocalReduceMotion.current
    // Loop phase in 0..1: advanced by hand so pausing freezes it and resuming continues from the same frame.
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying, reduceMotion) {
        if (!isPlaying || reduceMotion) return@LaunchedEffect
        var last = androidx.compose.runtime.withFrameNanos { it }
        while (true) {
            val now = androidx.compose.runtime.withFrameNanos { it }
            phase = (phase + (now - last) / 1_000_000_000f / DRIFT_PERIOD_S) % 1f
            last = now
        }
    }
    Box(Modifier.fillMaxSize()) {
        FullBleedCover(
            song,
            Modifier.graphicsLayer {
                if (reduceMotion) return@graphicsLayer
                val angle = phase * 2f * PI.toFloat()
                val zoom = 0.5f - 0.5f * cos(angle) // 0..1..0 over a loop
                val s = DRIFT_SCALE_MIN + (DRIFT_SCALE_MAX - DRIFT_SCALE_MIN) * zoom
                scaleX = s
                scaleY = s
                translationX = sin(angle) * size.width * 0.02f
                translationY = (zoom - 0.5f) * size.height * 0.015f
            },
        )
        Box(
            Modifier.fillMaxSize().drawWithCache {
                val brush = Brush.radialGradient(
                    0.5f to Color.Transparent,
                    1f to scrims.scrim.copy(alpha = VIGNETTE_ALPHA),
                    center = Offset(size.width / 2f, size.height / 2f),
                    radius = hypot(size.width, size.height) / 2f,
                )
                onDrawBehind { drawRect(brush) }
            },
        )
        EdgeScrim(top = true, heightFraction = 0.2f, scrim = scrims.scrim, peak = scrims.topPeak)
        EdgeScrim(top = false, heightFraction = 0.7f, scrim = scrims.scrim, peak = scrims.bottomPeak)
    }
}

/**
 * Spotlight: the title sits over the cover's lower edge and only the seek bar and transport are shown. A tap on the
 * cover shows or hides the rest (secondary row and view switcher), which hides itself after four seconds without
 * a touch (never while a screen reader explores by touch, or while lyrics are on the cover). Immersive is a long
 * press on the cover. A swipe still skips.
 */
@Composable
internal fun SpotlightPane(c: CoverPaneContext) {
    var extras by rememberSaveable { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val touchExploration = remember(context) {
        context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
    }
    val touches = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST) }
    LaunchedEffect(extras, touchExploration, c.lyricsOnArt) {
        if (!extras || touchExploration || c.lyricsOnArt) return@LaunchedEffect
        touches.onStart { emit(Unit) }.collectLatest {
            delay(AUTO_HIDE_MS)
            extras = false
        }
    }
    val showExtras = (extras || c.lyricsOnArt) && !c.immersive
    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp).pointerInput(Unit) {
            // Watches (never consumes) so any touch on the controls restarts the auto-hide timer.
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press || event.type == PointerEventType.Move) touches.tryEmit(Unit)
                }
            }
        },
    ) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            CoverTapArea(
                c.actions, c.immersive, c.lyricsOnArt, c.artLyrics, Modifier.fillMaxSize(),
                onTap = { extras = !extras },
                onLongPress = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    c.actions.onToggleImmersive()
                },
                tapLabel = stringResource(if (extras) R.string.np_spotlight_extras_hide else R.string.np_spotlight_extras_show),
                longPressLabel = stringResource(if (c.immersive) R.string.np_immersive_exit else R.string.np_immersive_enter),
            )
            if (!c.lyricsOnArt) CoverTitle(c.song, c.actions, centered = false, modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 8.dp))
        }
        c.visualizer?.invoke()
        c.seekBar()
        Transport(c.state, c.actions)
        AnimatedVisibility(showExtras, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Column {
                SecondaryRow(c.state, c.isFavorite, c.actions, c.sleepTimerActive, c.mfxActive)
                ViewSwitcher(c.view, c.onViewChange, c.lyricsOnArt)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

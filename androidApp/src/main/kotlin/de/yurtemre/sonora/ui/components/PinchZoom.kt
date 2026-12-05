package de.yurtemre.sonora.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import de.yurtemre.sonora.shared.library.GridZoom

/**
 * Reports pinch steps: [onStep] gets the accumulated zoom (above 1 = fingers spreading) each time it crosses a
 * [GridZoom] threshold, then the accumulator restarts, so one long pinch can step more than once.
 *
 * Only gestures with two or more fingers down are looked at (and consumed, so the list under them does not
 * scroll); a single finger passes through untouched and scrolling and taps behave as before.
 */
@Composable
fun Modifier.pinchToZoomColumns(onStep: (Float) -> Unit): Modifier {
    val current by rememberUpdatedState(onStep)
    return this.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var scale = 1f
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2) {
                    val zoom = event.calculateZoom()
                    if (zoom != 1f) {
                        scale *= zoom
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                        if (GridZoom.isStep(scale)) {
                            current(scale)
                            scale = 1f
                        }
                    }
                }
            } while (event.changes.any { it.pressed })
        }
    }
}

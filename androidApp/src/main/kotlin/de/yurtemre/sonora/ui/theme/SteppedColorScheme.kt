package de.yurtemre.sonora.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.lerp

/**
 * Which frames of a colour change are shown. Early on, where [EmphasizedEasing] is fast, a step follows each visible
 * part of the way ([MIN_CHANGE]); on its long tail one follows after [MAX_WAIT_MS], so the fade never seems to stop. The
 * last [REST] of the way is not worth a step of its own. That makes at most 8 steps from 60 to 144 Hz.
 */
internal class ColorSteps {
    private var shown = 0f
    private var shownMs = 0f

    /** How far the colours are to be after [ms], or null while the ones on screen stay. */
    fun at(ms: Float): Float? {
        val curve = EmphasizedEasing.transform((ms / ColorTransitionMillis).coerceIn(0f, 1f))
        val progress = if (curve >= 1f - REST) 1f else curve
        if (progress <= shown || (progress < 1f && progress - shown < MIN_CHANGE && ms - shownMs < MAX_WAIT_MS)) return null
        shown = progress
        shownMs = ms
        return progress
    }

    private companion object {
        const val MIN_CHANGE = 0.14f
        const val MAX_WAIT_MS = 60f
        const val REST = 0.02f
    }
}

private class ShownScheme(scheme: ColorScheme) {
    var scheme by mutableStateOf(scheme)
}

/**
 * [target], reached in a few steps ([ColorSteps]) over [ColorTransitionMillis] when it changes. Every scheme on the way recomposes
 * the whole app (the theme's colours are read while composing), so a new one per frame costs 27 full compositions per
 * song at 60 Hz and twice that at 120 Hz. Without [animate], and whenever [session] changes, the target is shown at once.
 */
@Composable
internal fun rememberSteppedColorScheme(target: ColorScheme, animate: Boolean, session: Any?): ColorScheme {
    val shown = remember(session) { ShownScheme(target) }
    LaunchedEffect(shown, target, animate) {
        val from = shown.scheme
        if (from === target) return@LaunchedEffect
        if (animate) {
            val steps = ColorSteps()
            animate(0f, 1f, animationSpec = tween(ColorTransitionMillis, easing = LinearEasing)) { time, _ ->
                steps.at(time * ColorTransitionMillis)?.let { shown.scheme = if (it == 1f) target else lerp(from, target, it) }
            }
        }
        shown.scheme = target
    }
    return if (animate) shown.scheme else target
}

/** Every colour of [from] moved by [fraction] toward [to]. */
internal fun lerp(from: ColorScheme, to: ColorScheme, fraction: Float): ColorScheme = from.copy(
    primary = lerp(from.primary, to.primary, fraction),
    onPrimary = lerp(from.onPrimary, to.onPrimary, fraction),
    primaryContainer = lerp(from.primaryContainer, to.primaryContainer, fraction),
    onPrimaryContainer = lerp(from.onPrimaryContainer, to.onPrimaryContainer, fraction),
    inversePrimary = lerp(from.inversePrimary, to.inversePrimary, fraction),
    secondary = lerp(from.secondary, to.secondary, fraction),
    onSecondary = lerp(from.onSecondary, to.onSecondary, fraction),
    secondaryContainer = lerp(from.secondaryContainer, to.secondaryContainer, fraction),
    onSecondaryContainer = lerp(from.onSecondaryContainer, to.onSecondaryContainer, fraction),
    tertiary = lerp(from.tertiary, to.tertiary, fraction),
    onTertiary = lerp(from.onTertiary, to.onTertiary, fraction),
    tertiaryContainer = lerp(from.tertiaryContainer, to.tertiaryContainer, fraction),
    onTertiaryContainer = lerp(from.onTertiaryContainer, to.onTertiaryContainer, fraction),
    background = lerp(from.background, to.background, fraction),
    onBackground = lerp(from.onBackground, to.onBackground, fraction),
    surface = lerp(from.surface, to.surface, fraction),
    onSurface = lerp(from.onSurface, to.onSurface, fraction),
    surfaceVariant = lerp(from.surfaceVariant, to.surfaceVariant, fraction),
    onSurfaceVariant = lerp(from.onSurfaceVariant, to.onSurfaceVariant, fraction),
    surfaceTint = lerp(from.surfaceTint, to.surfaceTint, fraction),
    inverseSurface = lerp(from.inverseSurface, to.inverseSurface, fraction),
    inverseOnSurface = lerp(from.inverseOnSurface, to.inverseOnSurface, fraction),
    error = lerp(from.error, to.error, fraction),
    onError = lerp(from.onError, to.onError, fraction),
    errorContainer = lerp(from.errorContainer, to.errorContainer, fraction),
    onErrorContainer = lerp(from.onErrorContainer, to.onErrorContainer, fraction),
    outline = lerp(from.outline, to.outline, fraction),
    outlineVariant = lerp(from.outlineVariant, to.outlineVariant, fraction),
    scrim = lerp(from.scrim, to.scrim, fraction),
    surfaceBright = lerp(from.surfaceBright, to.surfaceBright, fraction),
    surfaceDim = lerp(from.surfaceDim, to.surfaceDim, fraction),
    surfaceContainer = lerp(from.surfaceContainer, to.surfaceContainer, fraction),
    surfaceContainerHigh = lerp(from.surfaceContainerHigh, to.surfaceContainerHigh, fraction),
    surfaceContainerHighest = lerp(from.surfaceContainerHighest, to.surfaceContainerHighest, fraction),
    surfaceContainerLow = lerp(from.surfaceContainerLow, to.surfaceContainerLow, fraction),
    surfaceContainerLowest = lerp(from.surfaceContainerLowest, to.surfaceContainerLowest, fraction),
    primaryFixed = lerp(from.primaryFixed, to.primaryFixed, fraction),
    primaryFixedDim = lerp(from.primaryFixedDim, to.primaryFixedDim, fraction),
    onPrimaryFixed = lerp(from.onPrimaryFixed, to.onPrimaryFixed, fraction),
    onPrimaryFixedVariant = lerp(from.onPrimaryFixedVariant, to.onPrimaryFixedVariant, fraction),
    secondaryFixed = lerp(from.secondaryFixed, to.secondaryFixed, fraction),
    secondaryFixedDim = lerp(from.secondaryFixedDim, to.secondaryFixedDim, fraction),
    onSecondaryFixed = lerp(from.onSecondaryFixed, to.onSecondaryFixed, fraction),
    onSecondaryFixedVariant = lerp(from.onSecondaryFixedVariant, to.onSecondaryFixedVariant, fraction),
    tertiaryFixed = lerp(from.tertiaryFixed, to.tertiaryFixed, fraction),
    tertiaryFixedDim = lerp(from.tertiaryFixedDim, to.tertiaryFixedDim, fraction),
    onTertiaryFixed = lerp(from.onTertiaryFixed, to.onTertiaryFixed, fraction),
    onTertiaryFixedVariant = lerp(from.onTertiaryFixedVariant, to.onTertiaryFixedVariant, fraction),
)

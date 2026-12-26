package de.yurtemre.sonora.ui.screens.home.dashboard.shelf

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.hct.Hct
import de.yurtemre.sonora.shared.model.HomePrefs
import de.yurtemre.sonora.ui.theme.ContrastMath
import de.yurtemre.sonora.ui.theme.ThemeContrast
import kotlin.math.abs

/** The [fill] of a record's spine and slab, and the [ink] of the text on it (always at least 4.5:1). */
@Immutable
data class SpineColors(val fill: Color, val ink: Color)

/**
 * Flat colours for a record from its cover's [seed]. The hue stays; the tone moves only where text would not be
 * readable on it (the middle greys) or where the record would melt into the screen's surface.
 */
internal fun spineColors(seed: Color, scheme: ColorScheme): SpineColors {
    val hct = Hct.fromInt(seed.toArgb())
    val surface = Hct.fromInt(scheme.surface.toArgb()).tone
    var tone = hct.tone
    if (tone > 48 && tone < 56) tone = if (tone < 52) 48.0 else 56.0
    if (abs(tone - surface) < 12) tone = if (surface > 50) surface - 12 else surface + 14
    val fill = if (tone == hct.tone) seed.copy(alpha = 1f) else Color(Hct.from(hct.hue, hct.chroma, tone).toInt())
    val ink = if (tone >= 56) Hct.from(hct.hue, minOf(hct.chroma, 30.0), 10.0) else Hct.from(hct.hue, minOf(hct.chroma, 12.0), 97.0)
    return legible(fill, Color(ink.toInt()))
}

/** Colours of the app theme for records without a colour of their own; [index] picks one, so neighbours differ. */
internal fun themeSpineColors(index: Int, scheme: ColorScheme): SpineColors = with(scheme) {
    when (index.mod(THEME_SPINES)) {
        0 -> legible(primary, onPrimary)
        1 -> legible(secondary, onSecondary)
        2 -> legible(onSurface, surface)
        3 -> legible(tertiary, onTertiary)
        else -> legible(primaryContainer, onPrimaryContainer)
    }
}

internal const val THEME_SPINES = 5

/** The colours for something with the cover colour [seed], or those of the theme when it has none or the user wants them. */
@Composable
internal fun colorsOf(seed: Int?, index: Int, prefs: HomePrefs): SpineColors {
    val scheme = MaterialTheme.colorScheme
    return remember(seed, index, prefs.spineCoverColours, scheme) {
        if (prefs.spineCoverColours && seed != null) spineColors(Color(seed), scheme) else themeSpineColors(index, scheme)
    }
}

private fun legible(fill: Color, ink: Color): SpineColors =
    SpineColors(fill, if (ContrastMath.ratio(fill, ink) >= ThemeContrast.MIN_TEXT) ink else ThemeContrast.onColorFor(fill))

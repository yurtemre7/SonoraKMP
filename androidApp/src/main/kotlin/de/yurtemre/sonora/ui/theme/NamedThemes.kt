package de.yurtemre.sonora.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/** One accent of a [ThemeColors]: the fill and its content colour, then the quieter container pair. */
internal class Accent(val color: Long, val on: Long, val container: Long, val onContainer: Long)

/** The hand-picked colours of one brightness of a theme (DESIGN §1). [lightScheme] and [darkScheme] derive the neutral steps. */
internal class ThemeColors(val surface: Long, val ink: Long, val primary: Accent, val secondary: Accent, val tertiary: Accent)

/** A built-in colour theme beside Sleeve and Greenery. Its pitch black variant uses the neutral [withAmoledSurfaces]. */
internal class NamedTheme(light: ThemeColors, dark: ThemeColors) {
    val light: ColorScheme = lightScheme(light, inversePrimary = Color(dark.primary.color))
    val dark: ColorScheme = darkScheme(dark, inversePrimary = Color(light.primary.color))
}

/** Cherry blossom: deep cherry, young leaf and plum on petal white. */
internal val SakuraTheme = NamedTheme(
    light = ThemeColors(
        surface = 0xFFFAEEF1, ink = 0xFF2B1420,
        primary = Accent(0xFFB0245F, 0xFFFFFFFF, 0xFFFFD9E4, 0xFF3E0520),
        secondary = Accent(0xFF56693E, 0xFFFFFFFF, 0xFFDDE8C8, 0xFF1B260C),
        tertiary = Accent(0xFF6D3F7A, 0xFFFFFFFF, 0xFFF3DAF8, 0xFF2A0B34),
    ),
    dark = ThemeColors(
        surface = 0xFF1D1118, ink = 0xFFF6E3EA,
        primary = Accent(0xFFFFB0C8, 0xFF5E0F34, 0xFF8A1E4E, 0xFFFFD9E4),
        secondary = Accent(0xFFB9CF95, 0xFF24330F, 0xFF3D4F27, 0xFFDDE8C8),
        tertiary = Accent(0xFFE2B5EC, 0xFF431C50, 0xFF5B3468, 0xFFF3DAF8),
    ),
)

/** Deep water: teal, coral and reef blue. */
internal val LagoonTheme = NamedTheme(
    light = ThemeColors(
        surface = 0xFFE8F2F3, ink = 0xFF0B2326,
        primary = Accent(0xFF006874, 0xFFFFFFFF, 0xFFBDEBF2, 0xFF001F24),
        secondary = Accent(0xFFB83E2A, 0xFFFFFFFF, 0xFFFFDAD2, 0xFF3D0A02),
        tertiary = Accent(0xFF2F5597, 0xFFFFFFFF, 0xFFD8E2FF, 0xFF001A42),
    ),
    dark = ThemeColors(
        surface = 0xFF0A1B1E, ink = 0xFFDCEEF0,
        primary = Accent(0xFF5FD8E8, 0xFF00363D, 0xFF004F58, 0xFFBDEBF2),
        secondary = Accent(0xFFFF9E88, 0xFF5A1509, 0xFF7C2A1B, 0xFFFFDAD2),
        tertiary = Accent(0xFFADC6FF, 0xFF0F2E60, 0xFF2B4678, 0xFFD8E2FF),
    ),
)

/** Club light: violet, acid lime and hot pink. */
internal val UltravioletTheme = NamedTheme(
    light = ThemeColors(
        surface = 0xFFF0EDFA, ink = 0xFF1B1333,
        primary = Accent(0xFF5B2BD9, 0xFFFFFFFF, 0xFFE4DAFF, 0xFF1D0061),
        secondary = Accent(0xFFC6F135, 0xFF1B2100, 0xFFC6F135, 0xFF1B2100),
        tertiary = Accent(0xFFA81E7B, 0xFFFFFFFF, 0xFFFFD8EC, 0xFF3B0028),
    ),
    dark = ThemeColors(
        surface = 0xFF120C24, ink = 0xFFEAE4FB,
        primary = Accent(0xFFBFA6FF, 0xFF2C0A86, 0xFF4A21B5, 0xFFE4DAFF),
        secondary = Accent(0xFFC6F135, 0xFF1B2100, 0xFFC6F135, 0xFF1B2100),
        tertiary = Accent(0xFFFF9BD2, 0xFF5C0041, 0xFF7F1560, 0xFFFFD8EC),
    ),
)

/** The stripes of a tape label: orange, mustard and teal on grey shell. */
internal val CassetteTheme = NamedTheme(
    light = ThemeColors(
        surface = 0xFFECECE9, ink = 0xFF241F1B,
        primary = Accent(0xFFB23607, 0xFFFFFFFF, 0xFFFFDBCC, 0xFF3A0B00),
        secondary = Accent(0xFFE9A820, 0xFF2A1C00, 0xFFE9A820, 0xFF2A1C00),
        tertiary = Accent(0xFF1F6F6B, 0xFFFFFFFF, 0xFFBFEAE6, 0xFF00201E),
    ),
    dark = ThemeColors(
        surface = 0xFF1A1614, ink = 0xFFEFE6E0,
        primary = Accent(0xFFFF9A6C, 0xFF4F1800, 0xFF7E2C08, 0xFFFFDBCC),
        secondary = Accent(0xFFE9A820, 0xFF2A1C00, 0xFFE9A820, 0xFF2A1C00),
        tertiary = Accent(0xFF86D2CC, 0xFF003734, 0xFF1C524E, 0xFFBFEAE6),
    ),
)

/** Ice light: glacier blue, aurora mint and dusk. */
internal val GlacierTheme = NamedTheme(
    light = ThemeColors(
        surface = 0xFFEAF1F7, ink = 0xFF10202E,
        primary = Accent(0xFF1D5E8C, 0xFFFFFFFF, 0xFFCBE6FF, 0xFF001E30),
        secondary = Accent(0xFF00695C, 0xFFFFFFFF, 0xFFB5EFE0, 0xFF00201A),
        tertiary = Accent(0xFF5A5F8A, 0xFFFFFFFF, 0xFFE0E0FF, 0xFF161B42),
    ),
    dark = ThemeColors(
        surface = 0xFF0D171F, ink = 0xFFE0EAF2,
        primary = Accent(0xFF9CCEF7, 0xFF003351, 0xFF0F4A72, 0xFFCBE6FF),
        secondary = Accent(0xFF8FE0CC, 0xFF00382E, 0xFF0A5145, 0xFFB5EFE0),
        tertiary = Accent(0xFFC2C5F5, 0xFF2B3059, 0xFF424771, 0xFFE0E0FF),
    ),
)

/** Listening bar: wine red, brass and olive. */
internal val MerlotTheme = NamedTheme(
    light = ThemeColors(
        surface = 0xFFF5EFEF, ink = 0xFF2A1216,
        primary = Accent(0xFF7B1E32, 0xFFFFFFFF, 0xFFFFDADD, 0xFF3F0011),
        secondary = Accent(0xFFD9A93A, 0xFF2B1D00, 0xFFD9A93A, 0xFF2B1D00),
        tertiary = Accent(0xFF5D6236, 0xFFFFFFFF, 0xFFE3E7B0, 0xFF1A1E00),
    ),
    dark = ThemeColors(
        surface = 0xFF1B1012, ink = 0xFFF3E4E5,
        primary = Accent(0xFFFFB2BA, 0xFF5A0F22, 0xFF7B1E32, 0xFFFFDADD),
        secondary = Accent(0xFFE0B44C, 0xFF2B1D00, 0xFFE0B44C, 0xFF2B1D00),
        tertiary = Accent(0xFFC7CB95, 0xFF30340E, 0xFF474B22, 0xFFE3E7B0),
    ),
)

/** Black and white print with one red spot colour. */
internal val MonoTheme = NamedTheme(
    light = ThemeColors(
        surface = 0xFFF2F2F2, ink = 0xFF111111,
        primary = Accent(0xFF111111, 0xFFFFFFFF, 0xFFD9D9D9, 0xFF111111),
        secondary = Accent(0xFFC81E2B, 0xFFFFFFFF, 0xFFFFDAD8, 0xFF410006),
        tertiary = Accent(0xFF5A5A5A, 0xFFFFFFFF, 0xFFE3E3E3, 0xFF1B1B1B),
    ),
    dark = ThemeColors(
        surface = 0xFF101010, ink = 0xFFEEEEEE,
        primary = Accent(0xFFF2F2F2, 0xFF111111, 0xFF3A3A3A, 0xFFF2F2F2),
        secondary = Accent(0xFFFF6B6B, 0xFF3B0006, 0xFF7A1118, 0xFFFFDAD8),
        tertiary = Accent(0xFFBDBDBD, 0xFF222222, 0xFF404040, 0xFFE3E3E3),
    ),
)

private fun lightScheme(t: ThemeColors, inversePrimary: Color): ColorScheme {
    val surface = Color(t.surface)
    val ink = Color(t.ink)
    fun step(f: Float) = lerp(surface, ink, f)
    return lightColorScheme(
        primary = Color(t.primary.color), onPrimary = Color(t.primary.on),
        primaryContainer = Color(t.primary.container), onPrimaryContainer = Color(t.primary.onContainer),
        inversePrimary = inversePrimary,
        secondary = Color(t.secondary.color), onSecondary = Color(t.secondary.on),
        secondaryContainer = Color(t.secondary.container), onSecondaryContainer = Color(t.secondary.onContainer),
        tertiary = Color(t.tertiary.color), onTertiary = Color(t.tertiary.on),
        tertiaryContainer = Color(t.tertiary.container), onTertiaryContainer = Color(t.tertiary.onContainer),
        background = surface, onBackground = ink,
        surface = surface, onSurface = ink,
        surfaceVariant = step(0.05f), onSurfaceVariant = step(0.78f),
        surfaceTint = Color(t.primary.color),
        inverseSurface = ink, inverseOnSurface = surface,
        error = Color(0xFFB3261E), onError = Color.White,
        outline = step(0.55f), outlineVariant = step(0.18f),
        surfaceBright = lerp(surface, Color.White, 0.5f), surfaceDim = step(0.1f),
        surfaceContainerLowest = Color.White, surfaceContainerLow = lerp(surface, Color.White, 0.5f),
        surfaceContainer = step(0.05f), surfaceContainerHigh = step(0.1f), surfaceContainerHighest = step(0.15f),
    )
}

private fun darkScheme(t: ThemeColors, inversePrimary: Color): ColorScheme {
    val surface = Color(t.surface)
    val ink = Color(t.ink)
    fun step(f: Float) = lerp(surface, ink, f)
    return darkColorScheme(
        primary = Color(t.primary.color), onPrimary = Color(t.primary.on),
        primaryContainer = Color(t.primary.container), onPrimaryContainer = Color(t.primary.onContainer),
        inversePrimary = inversePrimary,
        secondary = Color(t.secondary.color), onSecondary = Color(t.secondary.on),
        secondaryContainer = Color(t.secondary.container), onSecondaryContainer = Color(t.secondary.onContainer),
        tertiary = Color(t.tertiary.color), onTertiary = Color(t.tertiary.on),
        tertiaryContainer = Color(t.tertiary.container), onTertiaryContainer = Color(t.tertiary.onContainer),
        background = surface, onBackground = ink,
        surface = surface, onSurface = ink,
        surfaceVariant = step(0.08f), onSurfaceVariant = step(0.72f),
        surfaceTint = Color(t.primary.color),
        inverseSurface = ink, inverseOnSurface = surface,
        error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
        outline = step(0.5f), outlineVariant = step(0.2f),
        surfaceBright = step(0.14f), surfaceDim = surface,
        surfaceContainerLowest = lerp(surface, Color.Black, 0.35f), surfaceContainerLow = step(0.04f),
        surfaceContainer = step(0.08f), surfaceContainerHigh = step(0.12f), surfaceContainerHighest = step(0.16f),
    )
}

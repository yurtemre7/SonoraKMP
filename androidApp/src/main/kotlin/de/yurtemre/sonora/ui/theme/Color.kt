package de.yurtemre.sonora.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/** Sleeve palette (DESIGN §1). Flat colours only. */
object SleeveColors {
    val Fog = Color(0xFFE9EBEF)
    val Ink = Color(0xFF141A2E)
    val Cobalt = Color(0xFF2A44D4)
    val Label = Color(0xFFF2C230)
    val Moss = Color(0xFF4F7A5A)
    val Night = Color(0xFF10142A)

    val AmoledBackground = Color(0xFF000000)
    val AmoledContainerLow = Color(0xFF05070B)
    val AmoledContainer = Color(0xFF0A0D14)
    val AmoledContainerHigh = Color(0xFF111520)
    val AmoledContainerHighest = Color(0xFF161B28)
    val AmoledSurfaceVariant = Color(0xFF0E121C)
}

/** Neutral true-black AMOLED surfaces for dynamic/custom themes (no navy cast). */
object AmoledColors {
    val Background = Color(0xFF000000)
    val ContainerLow = Color(0xFF050505)
    val Container = Color(0xFF0A0A0A)
    val ContainerHigh = Color(0xFF121212)
    val ContainerHighest = Color(0xFF181818)
    val SurfaceVariant = Color(0xFF0F0F0F)
    val SurfaceBright = Color(0xFF1A1A1A)
    val OutlineVariant = Color(0xFF262626)
}

/** Color source setting (mirrors Flutter "Color source"). Shared storage name `afterglow` maps to [Sleeve]. */
enum class ThemeColorSourceUi { Sleeve, Greenery, Sakura, Lagoon, Ultraviolet, Cassette, Glacier, Merlot, Mono, System, AlbumArt, Custom }

/** Theme mode setting. */
enum class ThemeModeUi { System, Light, Dark }

/**
 * Greenery palette — hand-tuned botanical green scheme inspired by Coolors "Botanical Green Haven"
 * (#1A1F16, #1E3F20, #345830, #4A7856, #94ECBE), Coolors "Earthy Tones" (#2C6E49, #D68C45), and
 * Everforest sage (#A7C080). Every foreground/background pair passes WCAG AA (≥ 5.1:1).
 */
object GreeneryColors {
    val Dew = Color(0xFFF2F5F0)
    val Canopy = Color(0xFF162118)
    val Turf = Color(0xFF2C6E49)
    val Fern = Color(0xFF4A7856)
    val Sage = Color(0xFFA7C080)
    val Celadon = Color(0xFF94ECBE)
    val Hunter = Color(0xFF345830)
    val Ochre = Color(0xFF9E5B1E)
    val Apricot = Color(0xFFE6AE73)
    val Pine = Color(0xFF121812)

    val AmoledBackground = Color(0xFF000000)
    val AmoledContainerLow = Color(0xFF050906)
    val AmoledContainer = Color(0xFF0A100B)
    val AmoledContainerHigh = Color(0xFF111912)
    val AmoledContainerHighest = Color(0xFF162118)
    val AmoledSurfaceVariant = Color(0xFF0E150F)
}

/** Hand-tuned Sleeve light roles (DESIGN §1). */
val SleeveLightScheme: ColorScheme = lightColorScheme(
    primary = SleeveColors.Cobalt,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE2FF),
    onPrimaryContainer = Color(0xFF0B1A6B),
    inversePrimary = Color(0xFF9DB0FF),
    secondary = SleeveColors.Label,
    onSecondary = SleeveColors.Ink,
    secondaryContainer = SleeveColors.Label,
    onSecondaryContainer = SleeveColors.Ink,
    tertiary = SleeveColors.Moss,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFCFE6D4),
    onTertiaryContainer = Color(0xFF12301B),
    background = SleeveColors.Fog,
    onBackground = SleeveColors.Ink,
    surface = SleeveColors.Fog,
    onSurface = SleeveColors.Ink,
    surfaceVariant = Color(0xFFE1E4EA),
    onSurfaceVariant = Color(0xFF454C63),
    surfaceTint = SleeveColors.Cobalt,
    inverseSurface = SleeveColors.Ink,
    inverseOnSurface = SleeveColors.Fog,
    error = Color(0xFFB3261E),
    onError = Color.White,
    outline = Color(0xFF767D93),
    outlineVariant = Color(0xFFC3C8D4),
    surfaceBright = Color(0xFFF3F4F7),
    surfaceDim = Color(0xFFD6DAE2),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF3F4F7),
    surfaceContainer = Color(0xFFE1E4EA),
    surfaceContainerHigh = Color(0xFFD6DAE2),
    surfaceContainerHighest = Color(0xFFCBD0DA),
)

/** Hand-tuned Sleeve dark roles (DESIGN §1). */
val SleeveDarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFF9DB0FF),
    onPrimary = Color(0xFF0B1A6B),
    primaryContainer = Color(0xFF2234A8),
    onPrimaryContainer = Color(0xFFDDE2FF),
    inversePrimary = SleeveColors.Cobalt,
    secondary = SleeveColors.Label,
    onSecondary = SleeveColors.Ink,
    secondaryContainer = SleeveColors.Label,
    onSecondaryContainer = SleeveColors.Ink,
    tertiary = Color(0xFF9CC7A6),
    onTertiary = Color(0xFF12301B),
    tertiaryContainer = Color(0xFF2E5638),
    onTertiaryContainer = Color(0xFFCFE6D4),
    background = SleeveColors.Night,
    onBackground = Color(0xFFE4E7F2),
    surface = SleeveColors.Night,
    onSurface = Color(0xFFE4E7F2),
    surfaceVariant = Color(0xFF1D2341),
    onSurfaceVariant = Color(0xFFA9AFC6),
    surfaceTint = Color(0xFF9DB0FF),
    inverseSurface = Color(0xFFE4E7F2),
    inverseOnSurface = SleeveColors.Ink,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    outline = Color(0xFF7C839C),
    outlineVariant = Color(0xFF363D5C),
    surfaceBright = Color(0xFF252C4D),
    surfaceDim = SleeveColors.Night,
    surfaceContainerLowest = Color(0xFF0B0E20),
    surfaceContainerLow = Color(0xFF171C36),
    surfaceContainer = Color(0xFF1D2341),
    surfaceContainerHigh = Color(0xFF252C4D),
    surfaceContainerHighest = Color(0xFF2D3558),
)

/** Hand-tuned Greenery light roles: botanical turf green, fern sage, warm ochre accent on dewy mist surfaces. */
val GreeneryLightScheme: ColorScheme = lightColorScheme(
    primary = GreeneryColors.Turf,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEEDB),
    onPrimaryContainer = Color(0xFF0A2E1B),
    inversePrimary = GreeneryColors.Celadon,
    secondary = GreeneryColors.Fern,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD7EBD9),
    onSecondaryContainer = Color(0xFF12311B),
    tertiary = GreeneryColors.Ochre,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF9DFC2),
    onTertiaryContainer = Color(0xFF3A1E04),
    background = GreeneryColors.Dew,
    onBackground = GreeneryColors.Canopy,
    surface = GreeneryColors.Dew,
    onSurface = GreeneryColors.Canopy,
    surfaceVariant = Color(0xFFE1E8DF),
    onSurfaceVariant = Color(0xFF3F4F42),
    surfaceTint = GreeneryColors.Turf,
    inverseSurface = GreeneryColors.Canopy,
    inverseOnSurface = GreeneryColors.Dew,
    error = Color(0xFFB3261E),
    onError = Color.White,
    outline = Color(0xFF6F7F71),
    outlineVariant = Color(0xFFC0CCC0),
    surfaceBright = Color(0xFFF8FAF7),
    surfaceDim = Color(0xFFD5DED3),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFECF1EA),
    surfaceContainer = Color(0xFFE1E8DF),
    surfaceContainerHigh = Color(0xFFD7E0D5),
    surfaceContainerHighest = Color(0xFFCCD7CA),
)

/** Hand-tuned Greenery dark roles: celadon mint, Everforest sage, warm apricot accent on deep pine surfaces. */
val GreeneryDarkScheme: ColorScheme = darkColorScheme(
    primary = GreeneryColors.Celadon,
    onPrimary = Color(0xFF0A2E1B),
    primaryContainer = Color(0xFF1E4D31),
    onPrimaryContainer = Color(0xFFCDEEDB),
    inversePrimary = GreeneryColors.Turf,
    secondary = GreeneryColors.Sage,
    onSecondary = Color(0xFF19280B),
    secondaryContainer = GreeneryColors.Hunter,
    onSecondaryContainer = Color(0xFFD7EBD9),
    tertiary = GreeneryColors.Apricot,
    onTertiary = Color(0xFF3B1E04),
    tertiaryContainer = Color(0xFF5C3812),
    onTertiaryContainer = Color(0xFFF9DFC2),
    background = GreeneryColors.Pine,
    onBackground = Color(0xFFE3ECE1),
    surface = GreeneryColors.Pine,
    onSurface = Color(0xFFE3ECE1),
    surfaceVariant = Color(0xFF1D271E),
    onSurfaceVariant = Color(0xFFA8B8A6),
    surfaceTint = GreeneryColors.Celadon,
    inverseSurface = Color(0xFFE3ECE1),
    inverseOnSurface = GreeneryColors.Canopy,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    outline = Color(0xFF788777),
    outlineVariant = Color(0xFF324034),
    surfaceBright = Color(0xFF283529),
    surfaceDim = GreeneryColors.Pine,
    surfaceContainerLowest = Color(0xFF0C110C),
    surfaceContainerLow = Color(0xFF172018),
    surfaceContainer = Color(0xFF1D271E),
    surfaceContainerHigh = Color(0xFF243125),
    surfaceContainerHighest = Color(0xFF2C3B2D),
)

/**
 * Neutral true-black AMOLED ("Pitch black") surface overrides for dynamic/custom themes (dark mode only).
 * Also overrides [ColorScheme.surfaceVariant] and disables [ColorScheme.surfaceTint] so M3 elevated
 * surfaces (sheets, nav bar, cards, dialogs) stay true black instead of tinting grey or navy.
 */
internal fun ColorScheme.withAmoledSurfaces(): ColorScheme = copy(
    background = AmoledColors.Background,
    surface = AmoledColors.Background,
    surfaceDim = AmoledColors.Background,
    surfaceVariant = AmoledColors.SurfaceVariant,
    surfaceTint = Color.Transparent,
    outlineVariant = AmoledColors.OutlineVariant,
    surfaceContainerLowest = AmoledColors.Background,
    surfaceContainerLow = AmoledColors.ContainerLow,
    surfaceContainer = AmoledColors.Container,
    surfaceContainerHigh = AmoledColors.ContainerHigh,
    surfaceContainerHighest = AmoledColors.ContainerHighest,
    surfaceBright = AmoledColors.SurfaceBright,
)

/** AMOLED ("Pitch black") surface overrides for Sleeve: pure black canvas with ultra-dark navy containers. */
internal fun ColorScheme.withSleeveAmoledSurfaces(): ColorScheme = copy(
    background = SleeveColors.AmoledBackground,
    surface = SleeveColors.AmoledBackground,
    surfaceDim = SleeveColors.AmoledBackground,
    surfaceVariant = SleeveColors.AmoledSurfaceVariant,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = SleeveColors.AmoledBackground,
    surfaceContainerLow = SleeveColors.AmoledContainerLow,
    surfaceContainer = SleeveColors.AmoledContainer,
    surfaceContainerHigh = SleeveColors.AmoledContainerHigh,
    surfaceContainerHighest = SleeveColors.AmoledContainerHighest,
    surfaceBright = SleeveColors.AmoledContainerHighest,
)

/** AMOLED ("Pitch black") surface overrides for Greenery: pure black canvas with ultra-dark forest containers. */
internal fun ColorScheme.withGreeneryAmoledSurfaces(): ColorScheme = copy(
    background = GreeneryColors.AmoledBackground,
    surface = GreeneryColors.AmoledBackground,
    surfaceDim = GreeneryColors.AmoledBackground,
    surfaceVariant = GreeneryColors.AmoledSurfaceVariant,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = GreeneryColors.AmoledBackground,
    surfaceContainerLow = GreeneryColors.AmoledContainerLow,
    surfaceContainer = GreeneryColors.AmoledContainer,
    surfaceContainerHigh = GreeneryColors.AmoledContainerHigh,
    surfaceContainerHighest = GreeneryColors.AmoledContainerHighest,
    surfaceBright = GreeneryColors.AmoledContainerHighest,
)

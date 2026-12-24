package de.yurtemre.sonora.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.materialkolor.Contrast
import com.materialkolor.PaletteStyle
import com.materialkolor.ktx.animateColorScheme
import com.materialkolor.rememberDynamicMaterialThemeState

/** M3 emphasized easing used for scheme transitions. */
val EmphasizedEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
const val ColorTransitionMillis = 450

/** Extra Sleeve tokens not covered by MaterialTheme. */
@Immutable
data class SleeveExtras(
    val sectionHeader: TextStyle = SectionHeaderTextStyle,
    val isDark: Boolean = false,
    val isAmoled: Boolean = false,
)

val LocalSleeveExtras = staticCompositionLocalOf { SleeveExtras() }

/**
 * The scheme the animated colours settle on (the target of [SonoraTheme]'s transition), for work that must not rerun
 * on every frame of a colour animation. Null outside [SonoraTheme].
 */
val LocalTargetColorScheme = staticCompositionLocalOf<ColorScheme?> { null }

/** System bar icon colours a screen that fills the window needs, `true` = dark icons (for a light bar). */
@Immutable
data class BarIconOverride(val darkStatusIcons: Boolean, val darkNavIcons: Boolean)

/**
 * A screen that fills the window (a cover-led Now Playing) sets this while it needs other icons than the theme's, and
 * clears it (null) when it leaves. [SonoraTheme] is the only code that touches the window's bar appearance.
 */
val LocalBarIconOverride = staticCompositionLocalOf<MutableState<BarIconOverride?>?> { null }

/** A11Y-06: provided by [SonoraTheme] from the system animation scales. */
val LocalReduceMotion = staticCompositionLocalOf { false }

@Composable
fun SonoraTheme(
    colorSource: ThemeColorSourceUi = ThemeColorSourceUi.Sleeve,
    themeMode: ThemeModeUi = ThemeModeUi.System,
    amoled: Boolean = false,
    seedColor: Color? = null,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeModeUi.System -> isSystemInDarkTheme()
        ThemeModeUi.Light -> false
        ThemeModeUi.Dark -> true
    }
    val pitchBlack = amoled && dark
    val barOverride = remember { mutableStateOf<BarIconOverride?>(null) }
    SystemBarIcons(dark, barOverride)

    val scheme = rememberSchemeFor(colorSource, dark, pitchBlack, seedColor)
    val reduceMotion = rememberReduceMotion()
    val animated = animateColorScheme(
        colorScheme = scheme,
        animationSpec = { if (reduceMotion) androidx.compose.animation.core.snap() else tween(ColorTransitionMillis, easing = EmphasizedEasing) },
    )

    CompositionLocalProvider(
        LocalSleeveExtras provides SleeveExtras(isDark = dark, isAmoled = pitchBlack),
        LocalReduceMotion provides reduceMotion,
        LocalTargetColorScheme provides scheme,
        LocalBarIconOverride provides barOverride,
    ) {
        MaterialExpressiveTheme(
            colorScheme = animated,
            motionScheme = if (reduceMotion) ReducedMotionScheme else MotionScheme.expressive(),
            typography = SleeveTypography,
            shapes = SleeveShapes,
            content = content,
        )
    }
}

/** The scheme of a colour source as the app would draw it (also used by the theme cards in Settings). */
@Composable
internal fun rememberSchemeFor(
    source: ThemeColorSourceUi,
    dark: Boolean,
    amoled: Boolean,
    seed: Color?,
): ColorScheme {
    if (source == ThemeColorSourceUi.System && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val ctx = LocalContext.current
        val s = if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        return if (amoled) s.withAmoledSurfaces() else s
    }
    if (source == ThemeColorSourceUi.Greenery) {
        val s = if (dark) GreeneryDarkScheme else GreeneryLightScheme
        return if (amoled) s.withGreeneryAmoledSurfaces() else s
    }
    source.named?.let { theme ->
        val s = if (dark) theme.dark else theme.light
        return if (amoled) s.withAmoledSurfaces() else s
    }
    if (source == ThemeColorSourceUi.Sleeve || source == ThemeColorSourceUi.System || seed == null) {
        val s = if (dark) SleeveDarkScheme else SleeveLightScheme
        return if (amoled) s.withSleeveAmoledSurfaces() else s
    }
    val state = rememberDynamicMaterialThemeState(
        seedColor = seed,
        isDark = dark,
        isAmoled = amoled,
        style = PaletteStyle.TonalSpot,
        contrastLevel = Contrast.Default.value,
    )
    // A11Y-07: seeds whose TonalSpot scheme misses 4.5:1 fall back to medium contrast.
    val medium = rememberDynamicMaterialThemeState(
        seedColor = seed,
        isDark = dark,
        isAmoled = amoled,
        style = PaletteStyle.TonalSpot,
        contrastLevel = Contrast.Medium.value,
    )
    val s = if (ContrastMath.passes(state.colorScheme)) state.colorScheme else medium.colorScheme
    return if (amoled) s.withAmoledSurfaces() else s
}

internal val ThemeColorSourceUi.named: NamedTheme? get() = when (this) {
    ThemeColorSourceUi.Sakura -> SakuraTheme
    ThemeColorSourceUi.Lagoon -> LagoonTheme
    ThemeColorSourceUi.Ultraviolet -> UltravioletTheme
    ThemeColorSourceUi.Cassette -> CassetteTheme
    ThemeColorSourceUi.Glacier -> GlacierTheme
    ThemeColorSourceUi.Merlot -> MerlotTheme
    ThemeColorSourceUi.Mono -> MonoTheme
    ThemeColorSourceUi.Sleeve, ThemeColorSourceUi.Greenery, ThemeColorSourceUi.System,
    ThemeColorSourceUi.AlbumArt, ThemeColorSourceUi.Custom -> null
}

@Preview(name = "Sleeve light")
@Preview(name = "Sleeve dark", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SonoraThemePreview() {
    SonoraTheme {
        Surface {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Up next", style = LocalSleeveExtras.current.sectionHeader)
                Text("Sleeve", style = MaterialTheme.typography.displaySmall)
                Text("Play the music you own", style = MaterialTheme.typography.titleMedium)
                Text("Flat colour, one family.", style = MaterialTheme.typography.bodyMedium)
                Button(onClick = {}) { Text("Play") }
            }
        }
    }
}

/**
 * Status and navigation bar icons follow the app's resolved theme (Appearance: Light / Dark / System), not the
 * system's: with the app on Light and the phone on dark (or the other way round) `enableEdgeToEdge()` alone picks
 * icons for the wrong background. This is the only owner of the activity window's bar appearance: a screen that fills
 * the window and needs other icons (cover-led Now Playing) sets [LocalBarIconOverride] instead of touching the window,
 * and the effect applies `override ?: theme`. The override is read here, not in [SonoraTheme], so changing it does not
 * recompose the app.
 */
@Composable
private fun SystemBarIcons(dark: Boolean, override: State<BarIconOverride?>) {
    val view = LocalView.current
    if (view.isInEditMode) return
    val o = override.value
    // Keyed on the resolved flag and the override only: colour animations recompose the theme every frame.
    DisposableEffect(dark, o, view) {
        val window = view.context.findActivity()?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = o?.darkStatusIcons ?: !dark
            controller.isAppearanceLightNavigationBars = o?.darkNavIcons ?: !dark
        }
        onDispose { }
    }
}

/**
 * Theme-correct bar icons inside a full-screen Dialog, whose window [SonoraTheme] does not own: dark icons on the
 * light theme, light icons on the dark one. Call it from the dialog's content.
 */
@Composable
fun DialogSystemBarIcons(dark: Boolean = LocalSleeveExtras.current.isDark) {
    val view = LocalView.current
    if (view.isInEditMode) return
    DisposableEffect(dark, view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
        onDispose { }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

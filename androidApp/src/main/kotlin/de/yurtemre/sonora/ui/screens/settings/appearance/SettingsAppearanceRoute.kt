package de.yurtemre.sonora.ui.screens.settings.appearance

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.SeedColorBuckets
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.ThemeColorSource
import de.yurtemre.sonora.shared.model.ThemeModeSetting
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.screens.settings.ChipsRow
import de.yurtemre.sonora.ui.screens.settings.SegmentedRow
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import de.yurtemre.sonora.ui.theme.GreeneryColors
import de.yurtemre.sonora.ui.theme.SleeveColors
import io.ktor.client.request.get
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

private val DynamicColorSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
private const val EMBER = 0xFFE5573B.toInt()

/** SET-02: theme mode, pitch black, colour source and accent swatches. The Now Playing look has its own page. */
@Composable
fun SettingsAppearanceRoute(onBack: () -> Unit) {
    val repo: SettingsRepository = koinInject()
    val library: LibraryRepository = koinInject()
    val settings by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val seeds by remember(library) { library.songs.map { songs -> songs.mapNotNull { it.seedColor } } }
        .collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    fun save(block: suspend SettingsRepository.() -> Unit) { scope.launch { repo.block() } }

    val selectedSeed = settings.defaultThemeColor.toInt()
    val swatches = remember(seeds, selectedSeed) {
        val base = SeedColorBuckets.uniqueSwatches(seeds, EMBER)
        if (selectedSeed in base) base else base + selectedSeed
    }

    SettingsScaffold(stringResource(R.string.settings_appearance_title), onBack) {
        settingsGroup("theme", { stringResource(R.string.settings_section_theme) }) {
            row("theme_mode") {
                SegmentedRow(
                    title = stringResource(R.string.settings_theme_mode),
                    options = ThemeModeSetting.entries,
                    selected = settings.themeMode,
                    label = { stringResource(it.labelRes) },
                    onSelect = { save { setThemeMode(it) } },
                    icon = Icons.Rounded.BrightnessMedium,
                    optionIcon = { it.icon },
                )
            }
            row("amoled") {
                SwitchRow(
                    stringResource(R.string.settings_amoled_title), settings.amoledDark, { save { setAmoledDark(it) } },
                    icon = Icons.Outlined.DarkMode, subtitle = stringResource(R.string.settings_amoled_subtitle),
                    enabled = settings.themeMode != ThemeModeSetting.Light,
                )
            }
        }

        settingsGroup("colors", { stringResource(R.string.settings_section_colors) }) {
            val source = settings.themeColorSource
            row("color_source") {
                ChipsRow(
                    title = stringResource(R.string.settings_color_source),
                    options = ThemeColorSource.entries,
                    selected = source,
                    label = { stringResource(it.labelRes) },
                    onSelect = { save { setThemeColorSource(it) } },
                    icon = Icons.Rounded.Palette,
                    subtitle = stringResource(source.descRes),
                    enabled = { it != ThemeColorSource.System || DynamicColorSupported },
                    leading = { ColorSourceMark(it) },
                )
            }
            if (source == ThemeColorSource.AlbumArt || source == ThemeColorSource.Custom) row("swatches") {
                Column(Modifier.padding(bottom = 12.dp)) {
                    SettingsRow(
                        stringResource(if (source == ThemeColorSource.AlbumArt) R.string.settings_fallback_color else R.string.settings_accent_color),
                        icon = Icons.Rounded.Colorize,
                        subtitle = if (swatches.size <= 1) stringResource(R.string.settings_swatch_hint) else null,
                    )
                    SeedSwatchRow(swatches, selectedSeed, onSelect = { argb ->
                        save { setDefaultThemeColor(argb.toLong() and 0xFFFFFFFFL) }
                    })
                }
            }
        }
    }
}

/** What a colour source chip shows before its name: the palette's own colour, or where the colour comes from. */
@Composable
private fun ColorSourceMark(source: ThemeColorSource) {
    val dot = when (source) {
        ThemeColorSource.Afterglow -> SleeveColors.Cobalt
        ThemeColorSource.Greenery -> GreeneryColors.Turf
        else -> null
    }
    if (dot != null) {
        Box(Modifier.size(18.dp).background(dot, CircleShape).border(2.dp, MaterialTheme.colorScheme.surfaceContainerLow, CircleShape))
        return
    }
    val icon = when (source) {
        ThemeColorSource.System -> Icons.Rounded.Wallpaper
        ThemeColorSource.AlbumArt -> Icons.Rounded.Album
        else -> Icons.Rounded.Colorize
    }
    Icon(icon, null, Modifier.size(18.dp))
}

internal val ThemeModeSetting.labelRes: Int get() = when (this) {
    ThemeModeSetting.System -> R.string.settings_theme_system
    ThemeModeSetting.Light -> R.string.settings_theme_light
    ThemeModeSetting.Dark -> R.string.settings_theme_dark
}

private val ThemeModeSetting.icon: ImageVector get() = when (this) {
    ThemeModeSetting.System -> Icons.Rounded.BrightnessAuto
    ThemeModeSetting.Light -> Icons.Rounded.LightMode
    ThemeModeSetting.Dark -> Icons.Rounded.DarkMode
}

internal val ThemeColorSource.labelRes: Int get() = when (this) {
    ThemeColorSource.Afterglow -> R.string.settings_color_sleeve
    ThemeColorSource.Greenery -> R.string.settings_color_greenery
    ThemeColorSource.System -> R.string.settings_color_system
    ThemeColorSource.AlbumArt -> R.string.settings_color_album
    ThemeColorSource.Custom -> R.string.settings_color_custom
}

private val ThemeColorSource.descRes: Int get() = when (this) {
    ThemeColorSource.Afterglow -> R.string.settings_color_sleeve_desc
    ThemeColorSource.Greenery -> R.string.settings_color_greenery_desc
    ThemeColorSource.System -> R.string.settings_color_system_desc
    ThemeColorSource.AlbumArt -> R.string.settings_color_album_desc
    ThemeColorSource.Custom -> R.string.settings_color_custom_desc
}


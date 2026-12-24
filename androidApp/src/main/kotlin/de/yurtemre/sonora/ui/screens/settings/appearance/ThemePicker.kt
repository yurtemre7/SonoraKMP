package de.yurtemre.sonora.ui.screens.settings.appearance

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.ThemeColorSource
import de.yurtemre.sonora.toUi
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.theme.LocalSleeveExtras
import de.yurtemre.sonora.ui.theme.rememberSchemeFor

/**
 * Colour theme setting: a grid of small cards, each drawn in the theme's own colours for the current brightness, so
 * light, dark and pitch black are previewed as they will look. Themes that follow something (wallpaper, artwork, an
 * accent colour) carry its icon. [seedFor] is the colour a followed theme starts from.
 */
@Composable
internal fun ThemePicker(
    selected: ThemeColorSource,
    seedFor: (ThemeColorSource) -> Color?,
    enabled: (ThemeColorSource) -> Boolean,
    onSelect: (ThemeColorSource) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Column(Modifier.padding(bottom = 16.dp)) {
        SettingsRow(stringResource(R.string.settings_color_source), icon = Icons.Rounded.Palette, subtitle = stringResource(selected.descRes))
        val columns = if (LocalDensity.current.fontScale >= 1.3f) 2 else 3
        Column(Modifier.padding(horizontal = 16.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeColorSource.entries.chunked(columns).forEach { line ->
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    line.forEach { source ->
                        ThemeCard(
                            source, seedFor(source), selected = source == selected, enabled = enabled(source),
                            onClick = {
                                if (source != selected) {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    onSelect(source)
                                }
                            },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                    repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ThemeCard(
    source: ThemeColorSource,
    seed: Color?,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val extras = LocalSleeveExtras.current
    val label = stringResource(source.labelRes)
    val theme = rememberSchemeFor(source.toUi(), dark = extras.isDark, amoled = extras.isAmoled, seed = seed)
    Surface(
        modifier = modifier.alpha(if (enabled) 1f else 0.38f)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        shape = MaterialTheme.shapes.large,
        color = cs.surfaceContainerHigh,
        border = BorderStroke(if (selected) 3.dp else 1.dp, if (selected) cs.primary else cs.outlineVariant),
    ) {
        Column {
            ThemeSwatch(theme, source.followIcon, selected)
            Text(
                label,
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge.copy(lineBreak = LineBreak.Heading, hyphens = Hyphens.None),
                autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = MaterialTheme.typography.labelLarge.fontSize),
                maxLines = if (' ' in label) 2 else 1, color = cs.onSurface, textAlign = TextAlign.Center,
            )
        }
    }
}

/** A tiny app in [theme]: a cover with two lines of text on the surface, and the three accents as dots. */
@Composable
private fun ThemeSwatch(theme: ColorScheme, icon: ImageVector?, selected: Boolean) {
    Column(Modifier.fillMaxWidth().background(theme.surface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).background(theme.primary, MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
                val mark = if (selected) Icons.Rounded.Check else icon
                if (mark != null) Icon(mark, null, Modifier.size(20.dp), tint = theme.onPrimary)
            }
            Spacer(Modifier.width(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.fillMaxWidth().height(6.dp).background(theme.onSurface, CircleShape))
                Box(Modifier.fillMaxWidth(0.6f).height(6.dp).background(theme.onSurfaceVariant, CircleShape))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(theme.primary, theme.secondary, theme.tertiary).forEach { Box(Modifier.weight(1f).height(10.dp).background(it, CircleShape)) }
        }
    }
}

/** What a theme that is not a fixed palette takes its colour from. */
private val ThemeColorSource.followIcon: ImageVector? get() = when (this) {
    ThemeColorSource.System -> Icons.Rounded.Wallpaper
    ThemeColorSource.AlbumArt -> Icons.Rounded.Album
    ThemeColorSource.Custom -> Icons.Rounded.Colorize
    else -> null
}

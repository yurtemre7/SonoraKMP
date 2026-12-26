package de.yurtemre.sonora.ui.screens.home.dashboard

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.home.WordMix
import de.yurtemre.sonora.shared.model.HomePrefs
import de.yurtemre.sonora.shared.model.HomeStyle
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.SonoraInsets
import de.yurtemre.sonora.ui.screens.settings.appearance.scaledTo
import de.yurtemre.sonora.ui.theme.SleeveShape
import de.yurtemre.sonora.ui.theme.sleeveStyle

internal val HomeStyle.labelRes: Int get() = when (this) {
    HomeStyle.Cards -> R.string.home_style_cards
    HomeStyle.Shelf -> R.string.home_style_shelf
    HomeStyle.Page -> R.string.home_style_page
    HomeStyle.Day -> R.string.home_style_day
    HomeStyle.Jukebox -> R.string.home_style_jukebox
}
internal val HomeStyle.descriptionRes: Int get() = when (this) {
    HomeStyle.Cards -> R.string.home_style_cards_desc
    HomeStyle.Shelf -> R.string.home_style_shelf_desc
    HomeStyle.Page -> R.string.home_style_page_desc
    HomeStyle.Day -> R.string.home_style_day_desc
    HomeStyle.Jukebox -> R.string.home_style_jukebox_desc
}

private val MiniWidth = 360.dp
private val MiniHeight = 640.dp

/** The user's own Home in [style], drawn [width] wide. It only shows: no taps, no focus, nothing for TalkBack. */
@Composable
internal fun HomeMiniature(
    style: HomeStyle, home: HomeUi, words: WordMix.Result?, weekly: List<Song>, userName: String, prefs: HomePrefs, width: Dp, modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val actions = remember { HomeActions() }
    Box(
        modifier.size(width, width * (MiniHeight / MiniWidth)).clip(SleeveShape).clearAndSetSemantics { }.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup(),
    ) {
        Box(Modifier.consumeWindowInsets(WindowInsets.safeDrawing).scaledTo(MiniWidth, MiniHeight, width)) {
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
                HomeInStyle(style, home, words, weekly, userName, prefs, NowLoaded(), actions)
            }
        }
        // Lies over it, so taps and drags reach only the card around it.
        Box(Modifier.matchParentSize().pointerInput(Unit) { })
    }
}

/** Shown over Home until the user has answered (`HomePrefs.asks`); putting it off keeps the style in use, at first the Shelf. */
@Composable
internal fun HomeStyleChooser(
    home: HomeUi, words: WordMix.Result?, weekly: List<Song>, userName: String, prefs: HomePrefs, onChoose: (HomeStyle) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val current = prefs.style ?: HomeStyle.Shelf
    BackHandler { onChoose(current) }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(cs.surface)
            // Home below gets no touches while this is open. Consuming them here would also cancel the taps on the cards.
            .pointerInput(Unit) { }
            .windowInsetsPadding(SonoraInsets.top),
        contentAlignment = Alignment.TopCenter,
    ) {
        val low = maxHeight < LowHeight
        val large = LocalDensity.current.fontScale >= 1.3f
        val room = maxWidth.coerceAtMost(840.dp) - 32.dp
        val columns = when { large && maxWidth < 600.dp -> 1; maxWidth >= 720.dp && !low -> 3; else -> 2 }
        val card = (room - 12.dp * (columns - 1)) / columns
        // Sideways the picture stands beside its words, so two styles are seen whole at once.
        val picture = when { low -> 116.dp; columns == 1 -> 200.dp; else -> card - 24.dp }
        Column(
            Modifier.widthIn(max = 840.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = if (low) 4.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.home_choose_title), Modifier.semantics { heading() }, style = if (low) MaterialTheme.typography.headlineSmall else ChooserTitle)
            Text(stringResource(R.string.home_choose_note), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            HomeStyle.entries.chunked(columns).forEach { row ->
                Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
                    row.forEach { style ->
                        val shell = Modifier.width(card).fillMaxHeight().clip(MaterialTheme.shapes.large).background(cs.surfaceContainerLow)
                            .clickable { onChoose(style) }.padding(12.dp)
                        val mini = @Composable {
                            HomeMiniature(style, home, words, weekly, userName, prefs, picture, Modifier.border(1.dp, cs.outlineVariant, SleeveShape))
                        }
                        val text = @Composable { m: Modifier ->
                            Column(m, Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(style.labelRes), style = MaterialTheme.typography.headlineSmall)
                                Text(stringResource(style.descriptionRes), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                                Button({ onChoose(style) }) { Text(stringResource(R.string.home_choose_use, stringResource(style.labelRes))) }
                            }
                        }
                        if (low) Row(shell, Arrangement.spacedBy(12.dp)) { mini(); text(Modifier.weight(1f)) }
                        else Column(shell, Arrangement.spacedBy(8.dp)) { mini(); text(Modifier.weight(1f)) }
                    }
                }
            }
            TextButton({ onChoose(current) }) {
                Text(prefs.style?.let { stringResource(R.string.home_choose_keep, stringResource(it.labelRes)) } ?: stringResource(R.string.home_choose_later))
            }
        }
    }
}

private val ChooserTitle = sleeveStyle(40, 43, 800, 75f)

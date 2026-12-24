package de.yurtemre.sonora.ui.screens.nowplaying

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.displayArtist
import de.yurtemre.sonora.ui.components.displayTitle

/** Magazine cover: a theme-coloured top scrim for the headline and a softer bottom shade under the control panel. */
@Composable
internal fun MagazineLayer(song: Song, scrims: CoverScrims) {
    Box(Modifier.fillMaxSize()) {
        FullBleedCover(song)
        HeaderScrim(scrims)
        TextScrim(scrims, vertical = true, alpha = scrims.bottomPeak * MAGAZINE_SHADE)
    }
}

/** The panel is the theme's surfaceContainer at this alpha, so the cover still shows through a little. */
private const val PANEL_ALPHA = MAGAZINE_PANEL_ALPHA

/**
 * Magazine: the headline (a very large bold title, up to three lines, shrinking until it fits, and the artist) sits
 * at the top under the header; the cover is free in the middle (tap = immersive, swipe = skip) and every control
 * lives in a translucent rounded panel of the theme's surface container at the bottom. There is no title near the controls.
 */
@Composable
internal fun MagazinePane(c: CoverPaneContext, modifier: Modifier = Modifier) {
    val base = baseColorScheme()
    Column(modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        if (!c.lyricsOnArt) MagazineHeadline(c.song, c.actions, Modifier.paneFade(c.fade))
        CoverTapArea(c.song, c.actions, c.immersive, c.lyricsOnArt, c.artLyrics, Modifier.weight(1f).fillMaxWidth().paneFade(c.fade))
        val shape = RoundedCornerShape(32.dp)
        // The real theme container at ~84%: the theme's own text keeps its contrast over any cover.
        val panel = base.surfaceContainer.copy(alpha = PANEL_ALPHA)
        Column(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp)
                // The panel itself is part of the pane's look and fades in with it; the controls on it never fade.
                .graphicsLayer {
                    // The shadow fades with the panel, so no dark patch shows before the panel does.
                    shadowElevation = 14.dp.toPx() * c.fade()
                    this.shape = shape
                    ambientShadowColor = Color.Black
                    spotShadowColor = Color.Black
                }
                .clip(shape).drawBehind { drawRect(panel.copy(alpha = panel.alpha * c.fade())) }
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            CoverControls(c)
        }
    }
}

@Composable
private fun MagazineHeadline(song: Song, actions: PlayerActions, modifier: Modifier = Modifier) {
    val base = MaterialTheme.typography.displayMedium
    // Shrinks in 10% steps until the title fits three lines (floor at 55%); resets for each song.
    var scale by remember(song.id, song.title) { mutableFloatStateOf(1f) }
    Column(modifier.fillMaxWidth().padding(top = 4.dp).reportCoverText(LocalCoverTextMetrics.current, CoverTextAnchor.HeadlineBottom)) {
        Text(
            song.displayTitle(),
            style = base.copy(
                fontSize = base.fontSize.scaled(scale),
                lineHeight = base.lineHeight.scaled(scale),
                shadow = Shadow(baseColorScheme().surface.copy(alpha = 0.5f), blurRadius = 12f),
            ),
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 3,
            overflow = TextOverflow.Clip,
            onTextLayout = { if (it.hasVisualOverflow && scale > MIN_HEADLINE_SCALE) scale = maxOf(MIN_HEADLINE_SCALE, scale * 0.9f) },
        )
        Text(
            displayArtist(song.artist),
            style = MaterialTheme.typography.titleLarge,
            // Solved for the header band (the headline's own region), not the bottom one.
            color = LocalCoverScrims.current?.topSecondary ?: MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.height(48.dp).clickable { actions.onOpenArtist(song) },
        )
    }
}

private const val MIN_HEADLINE_SCALE = 0.55f

private fun TextUnit.scaled(f: Float): TextUnit = if (isSpecified) this * f else this

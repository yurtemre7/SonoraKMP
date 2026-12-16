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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.displayArtist
import de.yurtemre.sonora.ui.components.displayTitle

/** Magazine cover: a heavy top scrim for the headline and a soft bottom shade under the control panel. */
@Composable
internal fun MagazineLayer(song: Song) {
    Box(Modifier.fillMaxSize()) {
        FullBleedCover(song)
        EdgeScrim(top = true, heightFraction = 0.42f, strong = 0.78f)
        EdgeScrim(top = false, heightFraction = 0.38f, strong = 0.6f)
    }
}

/**
 * Magazine: the headline (a very large bold title, up to three lines, shrinking until it fits, and the artist) sits
 * at the top under the header; the cover is free in the middle (tap = immersive, swipe = skip) and every control
 * lives in a dark translucent rounded panel at the bottom. There is no title near the controls.
 */
@Composable
internal fun MagazinePane(c: CoverPaneContext) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        if (!c.lyricsOnArt) MagazineHeadline(c.song, c.actions)
        CoverTapArea(c.actions, c.immersive, c.lyricsOnArt, c.artLyrics, Modifier.weight(1f).fillMaxWidth())
        val shape = RoundedCornerShape(32.dp)
        // Dark, themed tint at ~62% so light text keeps its contrast over any cover.
        val panel = lerp(cs.surface, Color.Black, 0.72f).copy(alpha = 0.62f)
        Column(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp)
                .shadow(14.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
                .clip(shape).background(panel).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            CoverControls(c)
        }
    }
}

@Composable
private fun MagazineHeadline(song: Song, actions: PlayerActions) {
    val base = MaterialTheme.typography.displayMedium
    // Shrinks in 10% steps until the title fits three lines (floor at 55%); resets for each song.
    var scale by remember(song.id, song.title) { mutableFloatStateOf(1f) }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(
            song.displayTitle(),
            style = base.copy(
                fontSize = base.fontSize.scaled(scale),
                lineHeight = base.lineHeight.scaled(scale),
                shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 12f),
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
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.height(48.dp).clickable { actions.onOpenArtist(song) },
        )
    }
}

private const val MIN_HEADLINE_SCALE = 0.55f

private fun TextUnit.scaled(f: Float): TextUnit = if (isSpecified) this * f else this

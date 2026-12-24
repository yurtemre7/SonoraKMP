package de.yurtemre.sonora.ui.screens.nowplaying

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.backdrop.rememberCornerPalette
import de.yurtemre.sonora.ui.components.displayAlbum
import de.yurtemre.sonora.ui.components.displayArtist
import de.yurtemre.sonora.ui.components.displayTitle

/** The Split tone colours for [song]'s cover under the current app theme (surface, onSurface and onSurfaceVariant of the base scheme). */
@Composable
internal fun rememberSplitToneColors(song: Song): SplitToneColors {
    // A solver: keyed on the target scheme, not the colours of a theme transition frame.
    val cs = targetColorScheme()
    val palette = rememberCornerPalette(song.artworkPath, song.seedColor)
    return remember(palette, song.seedColor, cs.surface, cs.onSurface, cs.onSurfaceVariant) {
        SplitToneMath.colors(palette, song.seedColor, cs.surface.toArgb(), cs.onSurface.toArgb(), cs.onSurfaceVariant.toArgb())
    }
}

/** The tone for [song]'s cover, eased when the song (and so the cover) changes. */
@Composable
internal fun rememberSplitTone(song: Song): Color {
    val colors = rememberSplitToneColors(song)
    val tone by animateColorAsState(Color(colors.tone), tween<Color>(durationMillis = 450), label = "splitTone")
    return tone
}

/** Where the fade into the tone starts and ends, as fractions of the screen height; the cover ends below [FADE_END]. */
internal const val FADE_START = 0.38f
private const val FADE_END = 0.68f

/** Eased (smoothstep) gradient stops from transparent to the solid [tone], so the fade has no visible edge. */
internal fun splitToneFadeStops(tone: Color): Array<Pair<Float, Color>> {
    val steps = 8
    return Array(steps + 1) { i ->
        val t = i / steps.toFloat()
        val eased = t * t * (3f - 2f * t)
        (FADE_START + (FADE_END - FADE_START) * t) to tone.copy(alpha = eased)
    }
}

/**
 * Split tone cover: the header scrim of Poster, then the cover eases into the solid [rememberSplitTone] colour. The
 * fade is fully opaque before the cover ends, so the join is invisible; [SplitTonePane] adds its own ramp, so the
 * title block never sits on the still-fading cover.
 */
@Composable
internal fun SplitToneLayer(song: Song, scrims: CoverScrims) {
    val tone = rememberSplitTone(song)
    Box(Modifier.fillMaxSize().background(tone)) {
        FullBleedCover(song, Modifier.fillMaxHeight(CoverBands.SPLIT_COVER).align(Alignment.TopCenter))
        Box(Modifier.fillMaxWidth().fillMaxHeight(CoverBands.SPLIT_COVER).align(Alignment.TopCenter)) { HeaderScrim(scrims) }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(*splitToneFadeStops(tone)),
            ),
        )
    }
}

/** Height of the ramp the title block brings with it above its top edge. */
private val TONE_RAMP = 72.dp
private val PANE_PADDING = 16.dp

/**
 * Paints the tone as an opaque field from this block's top edge down (and a smooth ramp above it), so what stands on
 * it never sits on the still-fading cover whatever the screen height or title length. Draws past the block's width
 * to the pane's side padding.
 */
private fun Modifier.toneField(tone: Color): Modifier = drawBehind {
    val ramp = TONE_RAMP.toPx()
    val pad = PANE_PADDING.toPx()
    val steps = 8
    val brush = Brush.verticalGradient(
        *Array(steps + 1) { i ->
            val t = i / steps.toFloat()
            t to tone.copy(alpha = t * t * (3f - 2f * t))
        },
        startY = -ramp,
        endY = 0f,
    )
    drawRect(brush, topLeft = Offset(-pad, -ramp), size = Size(size.width + 2 * pad, ramp))
    drawRect(tone, topLeft = Offset(-pad, 0f), size = Size(size.width + 2 * pad, size.height + 4000f))
}

/**
 * Split tone: the text block (accent bar, title, artist and album) stands on the opaque colour field, with the
 * controls under it. The text is the theme's onSurface on a tone that was adjusted to give it 4.5:1; the cover above
 * the field still taps to immersive and swipes to skip.
 */
@Composable
internal fun SplitTonePane(c: CoverPaneContext, modifier: Modifier = Modifier) {
    val tone = rememberSplitTone(c.song)
    Column(modifier.fillMaxSize().padding(horizontal = PANE_PADDING)) {
        CoverTapArea(c.song, c.actions, c.immersive, c.lyricsOnArt, c.artLyrics, Modifier.weight(1f).fillMaxWidth().paneFade(c.fade))
        Column(Modifier.fillMaxWidth().toneField(tone)) {
            if (!c.lyricsOnArt) Column(Modifier.paneFade(c.fade)) {
                Box(Modifier.width(40.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.onSurface))
                Spacer(Modifier.height(10.dp))
                Text(
                    c.song.displayTitle(),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    displayArtist(c.song.artist) + " · " + displayAlbum(c.song.album),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.height(48.dp).fillMaxWidth().clickable { c.actions.onOpenArtist(c.song) },
                )
            }
            CoverControls(c)
            Spacer(Modifier.height(16.dp))
        }
    }
}

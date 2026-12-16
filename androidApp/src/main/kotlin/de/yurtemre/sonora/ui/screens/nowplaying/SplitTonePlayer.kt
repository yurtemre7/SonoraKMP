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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.backdrop.rememberCornerPalette
import de.yurtemre.sonora.ui.components.displayAlbum
import de.yurtemre.sonora.ui.components.displayArtist
import de.yurtemre.sonora.ui.components.displayTitle

/** The tone and text colour for [song]'s cover, eased when the song (and so the cover) changes. */
@Composable
internal fun rememberSplitTone(song: Song): Pair<Color, Color> {
    val palette = rememberCornerPalette(song.artworkPath, song.seedColor)
    val colors = remember(palette, song.seedColor) { SplitToneMath.colors(palette, song.seedColor) }
    val spec = tween<Color>(durationMillis = 450)
    val tone by animateColorAsState(Color(colors.tone), spec, label = "splitTone")
    val onTone by animateColorAsState(Color(colors.onTone), spec, label = "splitOnTone")
    return tone to onTone
}

/** Where the fade into the tone starts and ends, as fractions of the screen height; the cover ends below [FADE_END]. */
private const val FADE_START = 0.38f
private const val FADE_END = 0.68f
private const val COVER_FRACTION = 0.74f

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
 * Split tone cover: the top scrim of Poster, then the cover eases into the solid [rememberSplitTone] colour. The fade
 * is fully opaque before the cover ends, so the join is invisible.
 */
@Composable
internal fun SplitToneLayer(song: Song) {
    val (tone, _) = rememberSplitTone(song)
    Box(Modifier.fillMaxSize().background(tone)) {
        FullBleedCover(song, Modifier.fillMaxHeight(COVER_FRACTION).align(Alignment.TopCenter))
        EdgeScrim(top = true, heightFraction = 0.22f, strong = 0.55f)
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(*splitToneFadeStops(tone)),
            ),
        )
    }
}

/**
 * Split tone: the text block (accent bar, title, artist and album) stands on the solid colour field, with the
 * controls under it. Everything on the field is light or dark depending on the field's luminance; the cover above it
 * still taps to immersive and swipes to skip.
 */
@Composable
internal fun SplitTonePane(c: CoverPaneContext) {
    val (_, onTone) = rememberSplitTone(c.song)
    OnCoverTheme(enabled = true, color = onTone) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                CoverTapArea(c.actions, c.immersive, c.lyricsOnArt, c.artLyrics, Modifier.fillMaxSize())
                if (!c.lyricsOnArt) {
                    Column(Modifier.align(Alignment.BottomStart).padding(bottom = 8.dp)) {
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
                }
            }
            CoverControls(c)
            Spacer(Modifier.height(16.dp))
        }
    }
}

package de.yurtemre.sonora.ui.screens.nowplaying

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.AlbumArt
import de.yurtemre.sonora.ui.components.backdrop.BlurSupported
import de.yurtemre.sonora.ui.components.displayArtist
import de.yurtemre.sonora.ui.components.displayTitle

/**
 * The print's paper follows the theme: the lightest container in the light theme (the white of a real print), a dark
 * container paper in dark and AMOLED (so the print stands out from a black screen).
 */
internal fun polaroidPaper(cs: androidx.compose.material3.ColorScheme): Color =
    if (cs.surface.luminance() >= 0.5f) cs.surfaceContainerLowest else cs.surfaceContainerHighest

private val PrintSide = 14.dp
private val PrintTop = 14.dp
private val PrintBottom = 44.dp
private const val PRINT_TILT_DEGREES = -3.5f
private const val VEIL_ALPHA = 0.5f

/**
 * Polaroid backdrop: the cover blurred (RenderEffect on Android 12+; below that the small 128 px decode is simply
 * scaled up, which looks soft the same way) under a veil of the theme surface (light in the light theme, dark in the
 * dark one), with the surface fading in at the top and the bottom.
 */
@Composable
internal fun PolaroidLayer(song: Song, scrims: CoverScrims) {
    Box(Modifier.fillMaxSize().background(scrims.scrim)) {
        val blur = if (BlurSupported) Modifier.blur(48.dp, BlurredEdgeTreatment.Rectangle) else Modifier
        AlbumArt(song.artworkPath, song.album, Modifier.fillMaxSize().then(blur), RectangleShape, decorative = true, artist = song.artist, placeholderText = false)
        Box(Modifier.fillMaxSize().background(scrims.scrim.copy(alpha = VEIL_ALPHA)))
        HeaderScrim(scrims)
        TextScrim(scrims, vertical = true, alpha = scrims.bottomPeak)
    }
}

/**
 * Polaroid: a sharp square print with an off-white border (thicker at the bottom), tilted about 3.5 degrees with a
 * strong shadow, in the upper area; the title and artist under it in a handwriting-style face (the system cursive
 * family, no font asset); the controls at the bottom. The print keeps the cover's behaviour: tap toggles immersive,
 * swipe skips, lyrics can sit over it. Tapping or swiping beside the print does the same.
 */
@Composable
internal fun PolaroidPane(c: CoverPaneContext, modifier: Modifier = Modifier) {
    val paperColor = polaroidPaper(baseColorScheme())
    Column(modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().paneFade(c.fade)) {
            CoverTapArea(c.song, c.actions, c.immersive, false, {}, Modifier.fillMaxSize(), isCover = false)
            val side = minOf(maxWidth - PrintSide * 2 - 16.dp, maxHeight - PrintTop - PrintBottom - 24.dp).coerceAtLeast(0.dp)
            val paper = RoundedCornerShape(4.dp)
            Box(
                Modifier.align(Alignment.Center)
                    .width(side + PrintSide * 2)
                    .movingCard(LocalMusicMotion.current)
                    .graphicsLayer {
                        rotationZ = PRINT_TILT_DEGREES
                        shadowElevation = 28.dp.toPx()
                        shape = paper
                        clip = false
                        ambientShadowColor = Color.Black
                        spotShadowColor = Color.Black
                    }
                    .background(paperColor, paper)
                    .padding(start = PrintSide, end = PrintSide, top = PrintTop, bottom = PrintBottom),
            ) {
                Box(Modifier.fillMaxWidth()) {
                    ArtworkArea(c.song, c.immersive, c.actions.onToggleImmersive, Modifier.fillMaxWidth(), c.queue, c.onSkipTo)
                    if (c.lyricsOnArt) Box(Modifier.matchParentSize()) { c.artLyrics() }
                }
            }
        }
        if (!c.lyricsOnArt) {
            Column(
                Modifier.fillMaxWidth().padding(top = 4.dp).reportCoverText(LocalCoverTextMetrics.current, CoverTextAnchor.TitleTop).paneFade(c.fade),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    c.song.displayTitle(),
                    style = MaterialTheme.typography.headlineMedium,
                    fontFamily = FontFamily.Cursive,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    displayArtist(c.song.artist),
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = FontFamily.Cursive,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.height(48.dp).fillMaxWidth().clickable { c.actions.onOpenArtist(c.song) },
                )
            }
        }
        CoverControls(c)
        Spacer(Modifier.height(16.dp))
    }
}


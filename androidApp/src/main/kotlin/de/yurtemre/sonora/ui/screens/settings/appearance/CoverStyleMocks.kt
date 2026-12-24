package de.yurtemre.sonora.ui.screens.settings.appearance

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import de.yurtemre.sonora.ui.screens.nowplaying.SplitToneMath
import de.yurtemre.sonora.ui.screens.nowplaying.polaroidPaper
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.ui.components.backdrop.BlurSupported
import kotlin.math.hypot

/**
 * A miniature of a cover-led style that fills its slot with the same composition as the real screen: the cover edge to
 * edge (Poster), fading into a stage (Cinema), a floating card (Gallery), a headline and a panel (Magazine), a vignette
 * (Spotlight), a solid colour field (Split tone) or a tilted print on a blurred cover (Polaroid).
 */
@Composable
internal fun CoverStyleMock(
    style: NowPlayingStyle,
    artworkPath: String?,
    seed: Color?,
    title: String,
    artist: String,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    // The same theme-following colours as the real screens: the surface is the scrim, onSurface the text.
    val scrim = cs.surface
    val ink = cs.onSurface
    Box(modifier.clipToBounds().background(scrim)) {
        when (style) {
            NowPlayingStyle.Poster -> {
                MockCover(artworkPath, Modifier.fillMaxSize())
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.7f).background(Brush.verticalGradient(listOf(Color.Transparent, scrim.copy(alpha = 0.9f)))))
                Column(Modifier.align(Alignment.BottomStart).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MockText(title, MaterialTheme.typography.titleLarge, FontWeight.Bold, ink)
                    PreviewControls()
                }
            }
            NowPlayingStyle.Cinema -> {
                MockCover(artworkPath, Modifier.fillMaxWidth().fillMaxHeight(0.62f).align(Alignment.TopCenter))
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(0.63f).background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to scrim)))
                Column(Modifier.align(Alignment.BottomStart).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MockText(title, MaterialTheme.typography.titleLarge, FontWeight.Bold, ink)
                    PreviewControls()
                }
            }
            NowPlayingStyle.Magazine -> {
                MockCover(artworkPath, Modifier.fillMaxSize())
                Box(Modifier.fillMaxWidth().fillMaxHeight(0.5f).background(Brush.verticalGradient(listOf(scrim.copy(alpha = 0.85f), Color.Transparent))))
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.4f).background(Brush.verticalGradient(listOf(Color.Transparent, scrim.copy(alpha = 0.6f)))))
                Column(Modifier.align(Alignment.TopStart).padding(12.dp)) {
                    MockText(title, MaterialTheme.typography.headlineMedium, FontWeight.ExtraBold, ink, maxLines = 2)
                    Spacer(Modifier.height(4.dp))
                    MockText(artist, MaterialTheme.typography.titleSmall, FontWeight.Normal, ink, alpha = 0.8f)
                }
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp)
                        .clip(RoundedCornerShape(20.dp)).background(cs.surfaceContainer.copy(alpha = 0.84f)).padding(horizontal = 14.dp, vertical = 10.dp),
                ) { PreviewControls() }
            }
            NowPlayingStyle.Spotlight -> {
                MockCover(artworkPath, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.12f; scaleY = 1.12f })
                Box(
                    Modifier.fillMaxSize().drawWithCache {
                        val brush = Brush.radialGradient(
                            0.45f to Color.Transparent, 1f to scrim.copy(alpha = 0.6f),
                            center = Offset(size.width / 2f, size.height / 2f), radius = hypot(size.width, size.height) / 2f,
                        )
                        onDrawBehind { drawRect(brush) }
                    },
                )
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.55f).background(Brush.verticalGradient(listOf(Color.Transparent, scrim.copy(alpha = 0.92f)))))
                Column(Modifier.align(Alignment.BottomStart).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MockText(title, MaterialTheme.typography.titleLarge, FontWeight.Bold, ink)
                    PreviewControls()
                }
            }
            NowPlayingStyle.SplitTone -> {
                val tone = Color(SplitToneMath.colors(null, (seed ?: cs.primary).toArgb(), scrim.toArgb(), ink.toArgb(), cs.onSurfaceVariant.toArgb()).tone)
                Box(Modifier.fillMaxSize().background(tone))
                MockCover(artworkPath, Modifier.fillMaxWidth().fillMaxHeight(0.62f).align(Alignment.TopCenter))
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.6f).background(Brush.verticalGradient(0f to tone.copy(alpha = 0f), 0.4f to tone.copy(alpha = 0.9f), 0.65f to tone)))
                Column(Modifier.align(Alignment.BottomStart).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.width(24.dp).height(3.dp).clip(CircleShape).background(ink))
                    MockText(title, MaterialTheme.typography.titleLarge, FontWeight.Bold, ink)
                    PreviewControls()
                }
            }
            else -> {
                // Polaroid
                MockCover(artworkPath, Modifier.fillMaxSize().then(if (BlurSupported) Modifier.blur(20.dp) else Modifier))
                Box(Modifier.fillMaxSize().background(scrim.copy(alpha = 0.5f)))
                Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.width(86.dp)
                            .graphicsLayer { rotationZ = -3.5f; shadowElevation = 10.dp.toPx(); shape = RoundedCornerShape(2.dp); clip = false }
                            .background(polaroidPaper(cs), RoundedCornerShape(2.dp))
                            .padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 20.dp),
                    ) { MockCover(artworkPath, Modifier.fillMaxWidth().aspectRatio(1f)) }
                    Spacer(Modifier.height(6.dp))
                    MockText(title, MaterialTheme.typography.titleMedium, FontWeight.Bold, ink, FontFamily.Cursive)
                    Spacer(Modifier.weight(1f))
                    PreviewControls()
                }
            }
        }
    }
}

/** The cover scaled a little over its slot so the sleeve's rounded corners fall outside the clip. */
@Composable
private fun MockCover(artworkPath: String?, modifier: Modifier) {
    Box(modifier.clipToBounds()) {
        PreviewCover(Modifier.fillMaxSize().graphicsLayer { scaleX = 1.06f; scaleY = 1.06f }, artworkPath)
    }
}

/** One or two lines of [text] in [color] in the miniature. */
@Composable
private fun MockText(
    text: String,
    style: TextStyle,
    weight: FontWeight,
    color: Color,
    family: FontFamily? = null,
    alpha: Float = 1f,
    maxLines: Int = 1,
) {
    Text(
        text, style = style, fontWeight = weight, fontFamily = family, color = color.copy(alpha = alpha),
        maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    )
}

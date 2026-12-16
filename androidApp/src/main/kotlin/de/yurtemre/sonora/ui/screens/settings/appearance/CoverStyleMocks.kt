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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.ui.components.backdrop.BlurSupported
import kotlin.math.hypot

/** The four newer cover-led styles are drawn as a whole miniature screen, not as a tile in the Modern layout. */
internal val NowPlayingStyle.hasScreenMock: Boolean
    get() = this == NowPlayingStyle.Magazine || this == NowPlayingStyle.Spotlight ||
        this == NowPlayingStyle.SplitTone || this == NowPlayingStyle.Polaroid

private val PaperColor = Color(0xFFFAF7F0)

/**
 * A miniature of Magazine, Spotlight, Split tone or Polaroid that fills its slot with the same composition as the
 * real screen (headline on top and a panel, a vignette, a solid colour field, or a tilted print on a blurred cover).
 * With [title] null (a small tile) the text is drawn as bars.
 */
@Composable
internal fun CoverStyleMock(
    style: NowPlayingStyle,
    artworkPath: String?,
    seed: Color?,
    title: String?,
    artist: String?,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Box(modifier.clipToBounds().background(Color.Black)) {
        when (style) {
            NowPlayingStyle.Magazine -> {
                MockCover(artworkPath, Modifier.fillMaxSize())
                Box(Modifier.fillMaxWidth().fillMaxHeight(0.5f).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent))))
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.4f).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))))
                Column(Modifier.align(Alignment.TopStart).padding(12.dp)) {
                    MockText(title, MaterialTheme.typography.headlineMedium, 0.85f, FontWeight.ExtraBold, maxLines = 2)
                    Spacer(Modifier.height(4.dp))
                    MockText(artist, MaterialTheme.typography.titleSmall, 0.6f, FontWeight.Normal, alpha = 0.8f)
                }
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp)
                        .clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 14.dp, vertical = 10.dp),
                ) { PreviewControls() }
            }
            NowPlayingStyle.Spotlight -> {
                MockCover(artworkPath, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.12f; scaleY = 1.12f })
                Box(
                    Modifier.fillMaxSize().drawWithCache {
                        val brush = Brush.radialGradient(
                            0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f),
                            center = Offset(size.width / 2f, size.height / 2f), radius = hypot(size.width, size.height) / 2f,
                        )
                        onDrawBehind { drawRect(brush) }
                    },
                )
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.55f).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f)))))
                Column(Modifier.align(Alignment.BottomStart).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MockText(title, MaterialTheme.typography.titleLarge, 0.6f, FontWeight.Bold)
                    PreviewControls()
                }
            }
            NowPlayingStyle.SplitTone -> {
                val tone = lerp(seed ?: cs.primary, Color.Black, 0.5f)
                Box(Modifier.fillMaxSize().background(tone))
                MockCover(artworkPath, Modifier.fillMaxWidth().fillMaxHeight(0.62f).align(Alignment.TopCenter))
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.6f).background(Brush.verticalGradient(0f to tone.copy(alpha = 0f), 0.4f to tone.copy(alpha = 0.9f), 0.65f to tone)))
                Column(Modifier.align(Alignment.BottomStart).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.width(24.dp).height(3.dp).clip(CircleShape).background(Color.White))
                    MockText(title, MaterialTheme.typography.titleLarge, 0.6f, FontWeight.Bold)
                    PreviewControls()
                }
            }
            else -> {
                // Polaroid
                MockCover(artworkPath, Modifier.fillMaxSize().then(if (BlurSupported) Modifier.blur(20.dp) else Modifier))
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
                Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.width(86.dp)
                            .graphicsLayer { rotationZ = -3.5f; shadowElevation = 10.dp.toPx(); shape = RoundedCornerShape(2.dp); clip = false }
                            .background(PaperColor, RoundedCornerShape(2.dp))
                            .padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 20.dp),
                    ) { MockCover(artworkPath, Modifier.fillMaxWidth().aspectRatio(1f)) }
                    Spacer(Modifier.height(6.dp))
                    MockText(title, MaterialTheme.typography.titleMedium, 0.45f, FontWeight.Bold, FontFamily.Cursive)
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

/** White text in the miniature, or a rounded bar of [barWidth] of the width when there is no [text]. */
@Composable
private fun MockText(
    text: String?,
    style: TextStyle,
    barWidth: Float,
    weight: FontWeight,
    family: FontFamily? = null,
    alpha: Float = 1f,
    maxLines: Int = 1,
) {
    if (text == null) {
        Box(Modifier.fillMaxWidth(barWidth).height(8.dp).clip(CircleShape).background(Color.White.copy(alpha = alpha)))
        return
    }
    Text(
        text, style = style, fontWeight = weight, fontFamily = family, color = Color.White.copy(alpha = alpha),
        maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    )
}

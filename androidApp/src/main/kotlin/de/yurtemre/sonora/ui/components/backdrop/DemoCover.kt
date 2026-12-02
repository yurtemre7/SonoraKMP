package de.yurtemre.sonora.ui.components.backdrop

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.min

/**
 * A stand-in sleeve for [DEMO_COVER]: the four [DemoPalette] corners blended bilinearly, with a soft glow and a few
 * record grooves. Drawn on a Canvas, so the pickers need no assets. [colorFilter] tints the whole cover (Duotone).
 */
@Composable
fun DemoCover(modifier: Modifier = Modifier, colorFilter: ColorFilter? = null, alpha: Float = 1f) {
    val image = remember { cornerBitmap(DemoPalette) }
    Canvas(modifier.clipToBounds()) {
        drawCorners(image, alpha = alpha, colorFilter = colorFilter)
        val r = min(size.width, size.height)
        val c = Offset(size.width * 0.62f, size.height * 0.42f)
        drawCircle(
            Brush.radialGradient(listOf(Color.White.copy(alpha = 0.35f), Color.Transparent), center = c, radius = r * 0.55f),
            radius = r * 0.55f,
            center = c,
            alpha = alpha,
            colorFilter = colorFilter,
        )
        for (i in 1..4) {
            drawCircle(
                Color.White.copy(alpha = 0.10f),
                radius = r * (0.12f + 0.07f * i),
                center = c,
                style = Stroke(width = r * 0.008f),
                alpha = alpha,
                colorFilter = colorFilter,
            )
        }
        drawCircle(Color.White.copy(alpha = 0.22f), radius = r * 0.05f, center = c, alpha = alpha, colorFilter = colorFilter)
    }
}

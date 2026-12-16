package de.yurtemre.sonora.ui.components.backdrop

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import de.yurtemre.sonora.shared.model.CornerColors
import de.yurtemre.sonora.shared.model.CornerPalette
import de.yurtemre.sonora.shared.model.PlayerBackdrop
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import de.yurtemre.sonora.ui.theme.LocalSleeveExtras
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** `artworkPath` value that draws [DemoCover] instead of loading an image (settings pickers without a song). */
const val DEMO_COVER = "demo://cover"

/** Whether the device can blur with RenderEffect (API 31+); older devices get a low-resolution "fake" blur. */
val BlurSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** Fraction the Tint backdrop is mixed toward the cover's seed colour (DESIGN §6.3). */
private const val BACKDROP_TINT = 0.12f

/** Opacity of the flat tint laid over the blurred sleeve (DESIGN §6.3). */
private const val BLUR_OVERLAY_ALPHA = 0.88f

/** Opacity of the Poster top scrim where the status bar and top-bar icons sit (DESIGN: overlays are surface at 88%). */
private const val POSTER_TOP_SCRIM_ALPHA = 0.88f

/** Height of the Poster top scrim: status bar plus the top-bar icon row, then a soft fade into the cover. */
private val POSTER_TOP_SCRIM_HEIGHT = 168.dp

/** Decode size of the cover for the fake blur below API 31; Coil's bilinear upscale does the blurring. */
private const val FAKE_BLUR_PX = 32

/** Decode size of a cover that is blurred anyway. */
private const val BLUR_SOURCE_PX = 512

/** Decode size of the sharp Poster cover. */
private const val SHARP_PX = 1024

private const val AURORA_PERIOD_MS = 22_000
private const val TWO_PI = (2 * PI).toFloat()

/**
 * Now Playing backdrop (DESIGN §6.3) in the chosen [backdrop] style, built from the cover at [artworkPath] (or
 * [DEMO_COVER]) and its [seed] colour. Every style but Tint ends in a theme-surface scrim strong enough for 4.5:1
 * text; songs (and styles) crossfade. [content] gets onSurface as its content colour. [animate] = false freezes Aurora.
 */
@Composable
fun PlayerBackdropView(
    backdrop: PlayerBackdrop,
    artworkPath: String?,
    seed: Color?,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val seedArgb = seed?.toArgb()
    val needsArt = backdrop != PlayerBackdrop.Tint && artworkPath != null
    val load = rememberPaletteLoad(if (needsArt) artworkPath else null, seedArgb)
    val target: Frame? = when {
        !needsArt -> TintFrame
        load == null -> null // still decoding: keep showing the previous frame
        else -> {
            val palette = load.palette ?: seedArgb?.let { CornerPalette(it, it, it, it) }
            if (palette == null) TintFrame else Frame(backdrop, artworkPath, palette)
        }
    }
    val held = remember { HeldFrame() }
    val frame = target ?: held.frame ?: TintFrame
    held.frame = frame

    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerLow).clipToBounds()) {
        Crossfade(
            targetState = frame,
            modifier = Modifier.matchParentSize(),
            animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(),
            label = "backdrop",
        ) { f ->
            Box(Modifier.fillMaxSize()) {
                val path = f.artworkPath
                val palette = f.palette
                if (path == null || palette == null) {
                    TintLayer(seed)
                } else when (f.backdrop) {
                    PlayerBackdrop.Tint -> TintLayer(seed)
                    PlayerBackdrop.Blur -> BlurLayer(path, palette, seed)
                    PlayerBackdrop.Poster -> PosterLayer(path, palette)
                    PlayerBackdrop.Mesh -> MeshLayer(palette)
                    PlayerBackdrop.Aurora -> AuroraLayer(path, palette, animate)
                    PlayerBackdrop.Duotone -> DuotoneLayer(path, palette)
                }
            }
        }
        // Not a Surface, so icons would otherwise default to black in dark theme.
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            content()
        }
    }
}

/** What one crossfade step shows; Tint needs neither path nor palette. */
private data class Frame(val backdrop: PlayerBackdrop, val artworkPath: String?, val palette: CornerPalette?)

private val TintFrame = Frame(PlayerBackdrop.Tint, null, null)

/** Last frame shown, kept (outside snapshot state) while the next cover's palette decodes. */
private class HeldFrame { var frame: Frame? = null }

// ---- Variants -------------------------------------------------------------------------------------------------

/** Flat surfaceContainerLow mixed [BACKDROP_TINT] toward [seed] (the classic look). */
@Composable
private fun TintLayer(seed: Color?) {
    val base = MaterialTheme.colorScheme.surfaceContainerLow
    val target = if (seed == null) base else lerp(base, seed, BACKDROP_TINT)
    val color by animateColorAsState(target, MaterialTheme.motionScheme.slowEffectsSpec(), label = "backdropTint")
    Spacer(Modifier.fillMaxSize().background(color))
}

/** The cover blurred 60dp under the flat tint at 88% (at least the contrast scrim). */
@Composable
private fun BlurLayer(path: String, palette: CornerPalette, seed: Color?) {
    val base = MaterialTheme.colorScheme.surfaceContainerLow
    val tint = if (seed == null) base else lerp(base, seed, BACKDROP_TINT)
    val alpha = max(BLUR_OVERLAY_ALPHA, rememberScrimAlpha(palette))
    Cover(path, Modifier.fillMaxSize(), blur = 60.dp)
    Spacer(Modifier.fillMaxSize().background(tint.copy(alpha = alpha)))
}

/**
 * Hero: four-corner gradient, the sharp cover as a full-width square at the top fading out over its bottom 35%,
 * a blurred copy behind it bleeding into the corners (API 31+), and a scrim ramping from 0.25 to the contrast alpha.
 */
@Composable
private fun BoxScope.PosterLayer(path: String, palette: CornerPalette) {
    val image = remember(palette) { cornerBitmap(palette) }
    Spacer(Modifier.fillMaxSize().drawBehind { drawCorners(image) })
    Box(Modifier.fillMaxWidth().aspectRatio(1f).align(Alignment.TopCenter)) {
        if (BlurSupported) {
            Cover(path, Modifier.matchParentSize(), blur = 40.dp, alpha = 0.6f, unboundedBlur = true)
        }
        Cover(
            path,
            Modifier
                .matchParentSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.verticalGradient(0f to Color.Black, 0.65f to Color.Black, 1f to Color.Transparent),
                        blendMode = BlendMode.DstIn,
                    )
                },
        )
    }
    val surface = MaterialTheme.colorScheme.surface
    val scrim = rememberScrimAlpha(palette)
    Spacer(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0f to surface.copy(alpha = 0.25f),
                0.45f to surface.copy(alpha = scrim),
                1f to surface.copy(alpha = scrim),
            ),
        ),
    )
    // Scrim behind the top-bar icons that fades out instead of ending in a hard edge: strong where the icons sit,
    // then dissolving into the cover so no flat bar shows (DESIGN §3: icons never sit on bare artwork).
    val top = max(POSTER_TOP_SCRIM_ALPHA, scrim)
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(POSTER_TOP_SCRIM_HEIGHT)
            .align(Alignment.TopCenter)
            .background(
                Brush.verticalGradient(
                    0f to surface.copy(alpha = top),
                    0.6f to surface.copy(alpha = top * 0.8f),
                    0.8f to surface.copy(alpha = top * 0.35f),
                    1f to Color.Transparent,
                ),
            ),
    )
}

/** The four corner colours blended bilinearly over the whole screen, plus the contrast scrim. */
@Composable
private fun MeshLayer(palette: CornerPalette) {
    val image = remember(palette) { cornerBitmap(palette) }
    Spacer(Modifier.fillMaxSize().drawBehind { drawCorners(image) })
    Scrim(rememberScrimAlpha(palette))
}

/**
 * Mesh at 60% with four corner-coloured light blobs drifting on Lissajous paths (one 22 s loop, read only in the
 * draw phase, so it never recomposes), and on API 31+ the cover blurred 80dp at 25%. Frozen when [animate] is false
 * or the system animations are off.
 */
@Composable
private fun AuroraLayer(path: String, palette: CornerPalette, animate: Boolean) {
    val image = remember(palette) { cornerBitmap(palette) }
    val colors = remember(palette) {
        listOf(palette.topStart, palette.topEnd, palette.bottomStart, palette.bottomEnd).map { Color(it).copy(alpha = 0.55f) }
    }
    val running = animate && !LocalReduceMotion.current
    val phase: State<Float> = if (running) {
        rememberInfiniteTransition(label = "aurora").animateFloat(
            initialValue = 0f,
            targetValue = TWO_PI,
            animationSpec = infiniteRepeatable(tween(AURORA_PERIOD_MS, easing = LinearEasing)),
            label = "auroraPhase",
        )
    } else {
        remember { mutableFloatStateOf(0.6f) }
    }
    Spacer(
        Modifier.fillMaxSize().drawBehind {
            drawCorners(image, alpha = 0.6f)
            val t = phase.value
            val w = size.width
            val h = size.height
            val radius = w * 0.7f
            for (i in 0 until 4) {
                val ax = if (i % 2 == 0) 0.2f else 0.8f
                val ay = if (i < 2) 0.2f else 0.8f
                val center = Offset(
                    w * (ax + 0.22f * sin(t * BLOB_FX[i] + BLOB_PHASE[i])),
                    h * (ay + 0.16f * cos(t * BLOB_FY[i] + BLOB_PHASE[i] * 0.7f)),
                )
                drawCircle(
                    Brush.radialGradient(listOf(colors[i], Color.Transparent), center = center, radius = radius),
                    radius = radius,
                    center = center,
                )
            }
        },
    )
    if (BlurSupported) Cover(path, Modifier.fillMaxSize(), blur = 80.dp, alpha = 0.25f)
    Scrim(rememberScrimAlpha(palette))
}

/** Integer frequency pairs so every blob closes its loop in one period. */
private val BLOB_FX = intArrayOf(1, 2, 3, 2)
private val BLOB_FY = intArrayOf(2, 1, 2, 3)
private val BLOB_PHASE = floatArrayOf(0f, 1.7f, 3.1f, 4.4f)

/** The cover in two theme-following colours (see [DuotoneMath]), blurred 24dp, scrim >= 0.7. */
@Composable
private fun DuotoneLayer(path: String, palette: CornerPalette) {
    val dark = LocalSleeveExtras.current.isDark
    val filter = remember(palette, dark) { duotoneFilter(palette, dark) }
    Cover(path, Modifier.fillMaxSize(), blur = 24.dp, colorFilter = filter)
    Scrim(max(0.7f, rememberScrimAlpha(palette)))
}

// ---- Building blocks ------------------------------------------------------------------------------------------

@Composable
private fun Scrim(alpha: Float) {
    Spacer(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = alpha)))
}

/** Smallest surface alpha over [palette] that keeps onSurface text at 4.5:1. */
@Composable
private fun rememberScrimAlpha(palette: CornerPalette): Float {
    val surface = MaterialTheme.colorScheme.surface.toArgb()
    val onSurface = MaterialTheme.colorScheme.onSurface.toArgb()
    return remember(palette, surface, onSurface) { CornerColors.scrimAlpha(palette, surface, onSurface) }
}

/**
 * The cover at [path] cropped to fill [modifier], or [DemoCover] for [DEMO_COVER]. With [blur] > 0 it is blurred
 * via RenderEffect on API 31+, else decoded at [FAKE_BLUR_PX] and upscaled bilinearly.
 */
@Composable
private fun Cover(
    path: String,
    modifier: Modifier,
    blur: Dp = 0.dp,
    alpha: Float = 1f,
    colorFilter: ColorFilter? = null,
    unboundedBlur: Boolean = false,
) {
    val blurred = blur > 0.dp
    val fake = blurred && !BlurSupported
    val m = if (blurred && BlurSupported) {
        modifier.blur(blur, if (unboundedBlur) BlurredEdgeTreatment.Unbounded else BlurredEdgeTreatment.Rectangle)
    } else {
        modifier
    }
    if (path == DEMO_COVER) {
        DemoCover(m, colorFilter = colorFilter, alpha = alpha)
        return
    }
    val context = LocalContext.current
    val request = remember(context, path, blurred, fake) {
        val builder = ImageRequest.Builder(context).data(path)
        when {
            fake -> builder.size(FAKE_BLUR_PX).precision(Precision.EXACT)
            blurred -> builder.size(BLUR_SOURCE_PX)
            else -> builder.size(SHARP_PX)
        }
        builder.build()
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        modifier = m,
        contentScale = ContentScale.Crop,
        alpha = alpha,
        colorFilter = colorFilter,
        filterQuality = FilterQuality.High,
    )
}

/** A 2x2 opaque bitmap of the four corners, for [drawCorners]. */
internal fun cornerBitmap(p: CornerPalette): ImageBitmap {
    val opaque = 0xFF000000.toInt()
    val pixels = intArrayOf(p.topStart or opaque, p.topEnd or opaque, p.bottomStart or opaque, p.bottomEnd or opaque)
    return Bitmap.createBitmap(pixels, 2, 2, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/**
 * Draws a [cornerBitmap] stretched so its pixel centres land on the four corners of the draw area; bilinear
 * filtering then yields the exact bilinear blend (the src (0.5,0.5)-(1.5,1.5) trick, done with an oversized dst).
 */
internal fun DrawScope.drawCorners(image: ImageBitmap, alpha: Float = 1f, colorFilter: ColorFilter? = null) {
    val w = size.width.roundToInt()
    val h = size.height.roundToInt()
    if (w <= 0 || h <= 0) return
    clipRect {
        drawImage(
            image = image,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(2, 2),
            dstOffset = IntOffset(-w / 2, -h / 2),
            dstSize = IntSize(w * 2, h * 2),
            alpha = alpha,
            colorFilter = colorFilter,
            filterQuality = FilterQuality.High,
        )
    }
}

/**
 * The two colours a Duotone cover is mapped to: the darkest and brightest of the four cover corners, both pulled toward
 * the theme's background side so the image never leaves the corner range the scrim is solved for. Dark theme: shadows
 * toward black, highlights slightly toward black. Light theme: shadows toward white, highlights slightly toward white.
 */
internal object DuotoneMath {
    private const val SHADOW_PULL = 0.25f
    private const val LIGHT_SHADOW_PULL = 0.35f
    private const val HIGHLIGHT_PULL = 0.15f

    /** (shadow, highlight) for [palette] in the resolved theme, [dark] or light. */
    fun endpoints(palette: CornerPalette, dark: Boolean): Pair<Color, Color> {
        val corners = listOf(palette.topStart, palette.topEnd, palette.bottomStart, palette.bottomEnd).map { Color(it or 0xFF000000.toInt()) }
        val darkest = corners.minBy { it.luminance() }
        val brightest = corners.maxBy { it.luminance() }
        val pull = if (dark) Color.Black else Color.White
        return lerp(darkest, pull, if (dark) SHADOW_PULL else LIGHT_SHADOW_PULL) to lerp(brightest, pull, HIGHLIGHT_PULL)
    }
}

/** Greyscale, then shadows -> [DuotoneMath] shadow colour and highlights -> its highlight colour. */
private fun duotoneFilter(p: CornerPalette, dark: Boolean): ColorFilter {
    val (shadow, highlight) = DuotoneMath.endpoints(p, dark)
    fun row(d: Float, l: Float) = floatArrayOf((l - d) * 0.2126f, (l - d) * 0.7152f, (l - d) * 0.0722f, 0f, d * 255f)
    val values = row(shadow.red, highlight.red) + row(shadow.green, highlight.green) + row(shadow.blue, highlight.blue) +
        floatArrayOf(0f, 0f, 0f, 1f, 0f)
    return ColorFilter.colorMatrix(ColorMatrix(values))
}

package de.yurtemre.sonora.ui.screens.nowplaying

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.playback.SpectrumBus
import de.yurtemre.sonora.shared.audio.spectrum.BeatPulse
import de.yurtemre.sonora.shared.model.DropTiming
import de.yurtemre.sonora.ui.components.STALE_NS
import de.yurtemre.sonora.ui.components.rememberLifecycleStarted
import de.yurtemre.sonora.ui.components.rememberPowerSaveMode
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import org.koin.compose.koinInject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * How Now playing moves with the music (D-169): the cover pulses with the kick, gathers itself before a drop and bursts
 * when it lands. [MusicMotionEffect] writes it once per display frame; everything that reads it does so while drawing,
 * so nothing recomposes.
 */
@Stable
internal class MusicMotion {
    private var frame by mutableIntStateOf(0)
    private var shownBeat = 0f
    private var shownBass = 0f
    private var shownBuild = 0f
    private var shownBurstMs = -1f

    /** The kick, 0..1. */
    val beat: Float get() = read(shownBeat)

    /** How much bass there is, 0..1, changing slowly. */
    val bass: Float get() = read(shownBass)

    /** 0..1 over the last seconds before a drop. */
    val build: Float get() = read(shownBuild)

    /** Time since the drop landed in ms, -1 when there is none. */
    val burstMs: Float get() = read(shownBurstMs)

    /** Where the cover is, for what is drawn around it. */
    var layer: LayoutCoordinates? = null
    var cover: LayoutCoordinates? = null

    /** The cover is a card that stands on the screen, not a picture that fills it. */
    var coverIsCard = false

    private fun read(value: Float): Float = if (frame < 0) 0f else value

    /** Only a change wakes the screen up. */
    fun show(beat: Float, bass: Float, build: Float, burstMs: Float) {
        if (beat == shownBeat && bass == shownBass && build == shownBuild && burstMs == shownBurstMs) return
        shownBeat = beat
        shownBass = bass
        shownBuild = build
        shownBurstMs = burstMs
        frame++
    }

    /** The size of the cover as a card: it shrinks a little before a drop and jumps when it lands. */
    fun cardScale(): Float = 1f + 0.022f * beat - 0.035f * build * build + 0.05f * punch(burstMs)

    /** The size of a cover that fills the screen; never below 1, which would show its edges. It closes in before a drop. */
    fun fullScale(): Float = 1f + 0.018f * beat + 0.05f * build * build + 0.07f * punch(burstMs)

    fun coverBounds(): Rect? {
        val l = layer?.takeIf { it.isAttached } ?: return null
        val c = cover?.takeIf { it.isAttached } ?: return null
        return l.localBoundingBoxOf(c, clipBounds = false).takeIf { it.width > 0 && it.height > 0 }
    }

    companion object {
        /** 1 right after the drop landed, back to 0 within about a second. */
        fun punch(burstMs: Float): Float = if (burstMs < 0f) 0f else min(1f, burstMs / 50f) * exp(-burstMs / 260f)
    }
}

/** Null while the cover does not move (setting off). */
internal val LocalMusicMotion = staticCompositionLocalOf<MusicMotion?> { null }

/** A cover that stands on the screen: what is drawn for a drop starts at its edges, and it moves with the music. */
internal fun Modifier.movingCard(motion: MusicMotion?): Modifier = if (motion == null) this else coverOf(motion, card = true).graphicsLayer {
    val s = motion.cardScale()
    scaleX = s
    scaleY = s
}

/** A cover that fills its area, cut at the edges of it. */
internal fun Modifier.movingFullCover(motion: MusicMotion?): Modifier = if (motion == null) this else clipToBounds().graphicsLayer {
    val s = motion.fullScale()
    scaleX = s
    scaleY = s
}

/** Tells [motion] where the free part of the cover is. */
internal fun Modifier.coverOf(motion: MusicMotion?, card: Boolean): Modifier = if (motion == null) this else onGloballyPositioned {
    motion.cover = it
    motion.coverIsCard = card
}

/**
 * Feeds [motion] while [active] (the song plays and the cover is on screen): the kick and the bass from what is heard
 * right now, the drops from the position in the song. Rests in the background, with reduced motion and with Battery saver.
 */
@Composable
internal fun MusicMotionEffect(motion: MusicMotion, active: Boolean, timing: DropTiming, speed: Float, positionMs: () -> Long) {
    val bus = koinInject<SpectrumBus>()
    val visible = rememberLifecycleStarted() && !LocalReduceMotion.current && !rememberPowerSaveMode()
    val on = visible && active
    val latestTiming by rememberUpdatedState(timing)
    val latestSpeed by rememberUpdatedState(speed)
    val latestPosition by rememberUpdatedState(positionMs)
    val pulse = remember(motion) { BeatPulse() }
    DisposableEffect(bus, visible) {
        if (visible) bus.register()
        onDispose { if (visible) bus.unregister() }
    }
    LaunchedEffect(motion, bus, on) {
        val bands = FloatArray(SpectrumBus.BANDS)
        val build = motion.build
        val burstMs = motion.burstMs
        var easedBuild = build
        var sincePause = 0f
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000f).coerceIn(1f, 100f)
            last = now
            val heard = on && bus.sample(bands) in 0..STALE_NS
            pulse.update(if (heard) bands else null, dt)
            if (on) {
                val position = latestPosition()
                // Eased, so a seek out of a build-up does not make the cover jump.
                val target = latestTiming.buildUp(position)
                easedBuild += (target - easedBuild) * (1f - exp(-dt / 70f))
                if (abs(target - easedBuild) < 0.003f) easedBuild = target
                motion.show(pulse.beat, pulse.bass, easedBuild, latestTiming.sinceDrop(position, latestSpeed) ?: -1f)
            } else {
                // Paused: what was there ends instead of hanging in the air.
                sincePause += dt
                val left = max(0f, 1f - sincePause / SETTLE_MS)
                val burst = if (burstMs < 0f) -1f else (burstMs + sincePause * 2).takeIf { it < DropTiming.BURST_MS } ?: -1f
                motion.show(pulse.beat, pulse.bass, build * left, burst)
                if (left == 0f && burst < 0f && pulse.isAtRest) break
            }
        }
    }
}

private const val SETTLE_MS = 300f

/** Where the drawing stays faint, as fractions of the height (or the width): text stands there. */
internal class MotionBand(val from: Float, val to: Float, val vertical: Boolean, val outside: Float)

/**
 * What is drawn around the cover (around the middle where a style has none): a glow that breathes with the bass, lines and sparks that close in before a drop and fly
 * out when it lands. It lies behind a card and over a cover that fills the screen, always under text and controls.
 *
 * No flashing (WCAG 2.3.1): the glow moves by a few percent of brightness, at most three times a second ([BeatPulse]); the
 * only bright moment is the drop itself.
 */
@Composable
internal fun MusicMotionLayer(motion: MusicMotion, color: Color, accent: Color, band: MotionBand?, modifier: Modifier = Modifier) {
    Spacer(
        modifier.fillMaxSize().clearAndSetSemantics { }.onGloballyPositioned { motion.layer = it }.graphicsLayer().drawBehind {
            val build = motion.build
            val burst = motion.burstMs
            val glow = glowAlpha(motion.beat, motion.bass, build, burst)
            if (glow <= 0f && build <= 0f && burst < 0f) return@drawBehind
            val bounds = motion.coverBounds() ?: Rect(Offset(size.width / 2, size.height * 0.4f), size.minDimension * 0.3f)
            val card = motion.coverIsCard
            // Around a card its own outline, in a picture a circle from the middle.
            val start = if (card) bounds else Rect(bounds.center, min(bounds.width, bounds.height) * 0.16f)
            val reach = size.minDimension * if (card) 0.42f else 0.5f
            val fade = band ?: MotionBand(
                (bounds.top / size.height).coerceIn(0f, 1f), (bounds.bottom / size.height).coerceIn(0f, 1f), vertical = true, outside = 0.25f,
            )
            clipRect {
                // A cover that fills the screen moves as a whole instead.
                if (band == null) drawGlow(if (card) start else bounds, color, glow)
                if (build > 0f) drawBuildUp(start, reach, card, build, color, accent, fade)
                if (burst >= 0f) drawBurst(start, reach, card, burst, color, accent, fade)
            }
        },
    )
}

/** How strong the glow behind a card is. What the kick adds stays far below the 10 % of brightness that count as a flash. */
internal fun glowAlpha(beat: Float, bass: Float, build: Float, burstMs: Float): Float =
    0.16f * bass + 0.07f * beat + 0.12f * build * build + 0.25f * MusicMotion.punch(burstMs)

private fun DrawScope.drawGlow(around: Rect, color: Color, alpha: Float) {
    if (alpha <= 0f) return
    val radius = around.maxDimension * 0.95f
    drawCircle(
        Brush.radialGradient(
            0f to color.copy(alpha = alpha), 0.55f to color.copy(alpha = alpha), 1f to Color.Transparent,
            center = around.center, radius = radius,
        ),
        radius, around.center,
    )
}

private const val TURN = (2 * PI).toFloat()
private const val SPARKS = 44

/** The same spark always goes the same way, so a frame depends on nothing but the position in the song. */
private fun scatter(i: Int, salt: Int): Float {
    val x = sin(i * 12.9898f + salt * 78.233f) * 43758.547f
    return x - floor(x)
}

/** The lines come in faster and faster; the sparks are drawn to the cover with them. */
private fun DrawScope.drawBuildUp(start: Rect, reach: Float, card: Boolean, build: Float, color: Color, accent: Color, fade: MotionBand) {
    val travelled = 7f * build * build
    for (i in 0 until 3) {
        val way = (travelled + i / 3f) % 1f
        drawOutline(start, reach * (1f - way), card, 1.5.dp.toPx() + 1.5.dp.toPx() * build, color, 0.6f * build * sin(way * PI.toFloat()), fade)
    }
    for (i in 0 until SPARKS) {
        val way = (travelled * (0.5f + 0.4f * scatter(i, 1)) + scatter(i, 2)) % 1f
        val angle = TURN * (i + scatter(i, 3)) / SPARKS + 0.5f * way
        val at = onOutline(start, reach * (1f - way * way), card, angle)
        drawSpark(at, (1.5f + 2f * scatter(i, 4)).dp.toPx(), if (i % 3 == 0) accent else color, 0.9f * build * sin(way * PI.toFloat()), fade)
    }
}

private fun DrawScope.drawBurst(start: Rect, reach: Float, card: Boolean, ms: Float, color: Color, accent: Color, fade: MotionBand) {
    for (i in 0 until 3) {
        val t = (ms - i * 110f) / 950f
        if (t < 0f || t >= 1f) continue
        val out = 1f - (1f - t) * (1f - t) * (1f - t)
        drawOutline(start, reach * 1.5f * out, card, (8f - 2f * i).dp.toPx() * (1f - t) + 1.dp.toPx(), if (i == 1) accent else color, (0.85f - 0.2f * i) * (1f - t), fade)
    }
    val t = ms / DropTiming.BURST_MS
    if (t >= 1f) return
    val out = 1f - (1f - t) * (1f - t) * (1f - t)
    for (i in 0 until SPARKS) {
        val angle = TURN * (i + scatter(i, 3)) / SPARKS
        val at = onOutline(start, reach * (0.5f + 1.3f * scatter(i, 5)) * out, card, angle) + Offset(0f, reach * 0.18f * t * t)
        drawSpark(at, (2.5f + 3.5f * scatter(i, 4)).dp.toPx() * (1f - 0.6f * t), if (i % 3 == 0) accent else color, 0.95f * (1f - t * t), fade)
    }
}

/** The outline of the cover (or a circle) [grow] further out. */
private fun DrawScope.drawOutline(start: Rect, grow: Float, card: Boolean, width: Float, color: Color, alpha: Float, fade: MotionBand) {
    if (alpha <= 0.01f) return
    val brush = fade.brush(this, color)
    val r = start.inflate(grow)
    val stroke = Stroke(width)
    if (card) drawRoundRect(brush, r.topLeft, r.size, CornerRadius(8.dp.toPx() + grow * 0.6f), alpha = alpha, style = stroke)
    else drawOval(brush, r.topLeft, Size(r.width, r.height), alpha = alpha, style = stroke)
}

private fun DrawScope.drawSpark(at: Offset, radius: Float, color: Color, alpha: Float, fade: MotionBand) {
    val a = alpha * fade.at(this, at)
    if (a > 0.01f) drawCircle(color.copy(alpha = a.coerceAtMost(1f)), radius, at)
}

/** The point on the outline [grow] further out, seen from the middle at [angle]. */
private fun onOutline(start: Rect, grow: Float, card: Boolean, angle: Float): Offset {
    val dx = cos(angle)
    val dy = sin(angle)
    val halfW = start.width / 2
    val halfH = start.height / 2
    val edge = if (card) min(halfW / max(abs(dx), 1e-3f), halfH / max(abs(dy), 1e-3f)) else halfW
    return start.center + Offset(dx, dy) * (edge + grow)
}

/** How wide the change from full to faint is. */
private const val RAMP = 0.1f

private fun MotionBand.stops(): List<Pair<Float, Float>> = listOf(
    0f to if (from <= 0f) 1f else outside,
    (from - RAMP).coerceAtLeast(0f) to if (from <= 0f) 1f else outside,
    from to 1f,
    (to - RAMP).coerceAtLeast(from) to 1f,
    to to if (to >= 1f) 1f else outside,
    1f to if (to >= 1f) 1f else outside,
)

private fun MotionBand.brush(scope: DrawScope, color: Color): Brush {
    val stops = stops().map { (at, a) -> at to color.copy(alpha = a) }.toTypedArray()
    return if (vertical) Brush.verticalGradient(*stops, endY = scope.size.height) else Brush.horizontalGradient(*stops, endX = scope.size.width)
}

private fun MotionBand.at(scope: DrawScope, point: Offset): Float {
    val p = if (vertical) point.y / scope.size.height else point.x / scope.size.width
    return when {
        from > 0f && p < from -> outside + (1f - outside) * ((p - from + RAMP) / RAMP).coerceIn(0f, 1f)
        to < 1f && p > to - RAMP -> 1f - (1f - outside) * ((p - to + RAMP) / RAMP).coerceIn(0f, 1f)
        else -> 1f
    }
}

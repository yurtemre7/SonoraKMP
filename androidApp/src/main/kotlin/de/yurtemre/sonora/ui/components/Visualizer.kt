package de.yurtemre.sonora.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import de.yurtemre.sonora.playback.SpectrumBus
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import kotlin.random.Random

/**
 * Spectrum bars for Now Playing (D-100). With [live] the 32 bars are the real spectrum of what is playing, read from the
 * [SpectrumBus] that the audio chain's tap fills: no microphone, no permission. Without it (the Appearance preview) it is a
 * decorative demo animation driven by [isPlaying] only.
 *
 * Live bars draw only while the lifecycle is STARTED, music is playing, and neither reduce motion nor Battery saver is on;
 * only then is a consumer registered on the bus (so the tap does any analysis at all). In every other state, and when no
 * frames arrive (offload or passthrough output, tap not in the chain yet), the bars settle on a static low profile.
 * Hidden from TalkBack: it is decoration.
 */
@Composable
fun Visualizer(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    bars: Int = SpectrumBus.BANDS,
    height: Dp = 28.dp,
    live: Boolean = false,
) {
    if (live) LiveSpectrum(isPlaying, modifier, height) else DemoBars(isPlaying, modifier, bars, height)
}

/** Resting profile shared by every non-animated state. */
private fun restLevel(i: Int): Float = 0.12f + 0.08f * ((i * 7) % 5) / 4f

@Composable
private fun LiveSpectrum(isPlaying: Boolean, modifier: Modifier, height: Dp) {
    val bus = koinInject<SpectrumBus>()
    val reduceMotion = LocalReduceMotion.current
    val powerSave = rememberPowerSaveMode()
    val started = rememberLifecycleStarted()
    val visible = started && !reduceMotion && !powerSave
    val active = visible && isPlaying
    val bands = SpectrumBus.BANDS
    val levels = remember { FloatArray(bands) { restLevel(it) } }
    val scratch = remember { FloatArray(bands) }
    var tick by remember { mutableIntStateOf(0) }

    DisposableEffect(bus, visible) {
        if (visible) bus.register()
        onDispose { if (visible) bus.unregister() }
    }
    LaunchedEffect(active, bus) {
        var lastNs = 0L
        while (true) {
            val nowNs = androidx.compose.runtime.withFrameNanos { it }
            val dt = if (lastNs == 0L) 16f else ((nowNs - lastNs) / 1_000_000f).coerceIn(1f, 100f)
            lastNs = nowNs
            val fresh = active && bus.sample(scratch) in 0..STALE_NS
            var settled = true
            for (i in 0 until bands) {
                val target = if (fresh) scratch[i] else restLevel(i)
                val rate = if (target > levels[i]) dt / 30f else dt / 140f
                levels[i] += (target - levels[i]) * rate.coerceAtMost(1f)
                if (kotlin.math.abs(levels[i] - target) > 0.004f) settled = false
            }
            tick++
            if (!active && settled) break // nothing left to animate: stop waking up every frame
        }
    }
    val from = MaterialTheme.colorScheme.primary
    val to = MaterialTheme.colorScheme.tertiary
    // Its own layer: without one, every frame would draw the titles, scrims and icons around it again.
    Canvas(modifier.graphicsLayer().fillMaxWidth().height(height).clearAndSetSemantics { }) {
        if (tick < 0) return@Canvas // reading the tick redraws on every frame without recomposing
        val step = size.width / bands
        val width = (step * 0.62f).coerceAtMost(8.dp.toPx())
        val baseline = size.height - width / 2f
        val room = (size.height - width).coerceAtLeast(0f)
        for (i in 0 until bands) {
            val x = step * i + step / 2f
            val h = room * levels[i].coerceIn(0f, 1f)
            drawLine(lerp(from, to, i / (bands - 1f)), Offset(x, baseline), Offset(x, baseline - h), width, StrokeCap.Round)
        }
    }
}

/** Frames older than this (the tap delivers about every 25 ms) count as "no audio reaching the tap". */
internal const val STALE_NS = 250_000_000L

@Composable
internal fun rememberLifecycleStarted(): Boolean {
    val owner = LocalLifecycleOwner.current
    var started by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ -> started = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return started
}

/** Battery saver: the live analysis stays off and the bars rest. Uses only the system's power-save broadcast. */
@Composable
internal fun rememberPowerSaveMode(): Boolean {
    val context = LocalContext.current
    val pm = remember(context) { context.getSystemService(PowerManager::class.java) }
    var saving by remember(pm) { mutableStateOf(pm?.isPowerSaveMode == true) }
    DisposableEffect(context, pm) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) { saving = pm?.isPowerSaveMode == true }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    return saving
}

/** Decorative level bars (P5-30) for the Appearance preview: [isPlaying] only, a static low profile under reduce motion. */
@Composable
private fun DemoBars(isPlaying: Boolean, modifier: Modifier, bars: Int, height: Dp) {
    val reduceMotion = LocalReduceMotion.current
    val levels = remember(bars) { List(bars) { Animatable(0.15f + 0.1f * ((it * 7) % 5) / 4f) } }
    LaunchedEffect(isPlaying, reduceMotion, levels) {
        if (!isPlaying || reduceMotion) return@LaunchedEffect
        coroutineScope {
            levels.forEachIndexed { i, a ->
                launch {
                    val rnd = Random(i * 31 + 7)
                    while (true) {
                        val ms = 140 + rnd.nextInt(220)
                        a.animateTo(0.12f + rnd.nextFloat() * 0.88f, tween(ms))
                    }
                }
            }
            delay(Long.MAX_VALUE)
        }
    }
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier.fillMaxWidth().height(height).clearAndSetSemantics { }) {
        val stroke = 3.dp.toPx()
        val step = size.width / bars
        levels.forEachIndexed { i, a ->
            val x = step * i + step / 2
            val h = (size.height * a.value).coerceAtLeast(stroke)
            drawLine(color, Offset(x, size.height), Offset(x, size.height - h), stroke, StrokeCap.Butt)
        }
    }
}

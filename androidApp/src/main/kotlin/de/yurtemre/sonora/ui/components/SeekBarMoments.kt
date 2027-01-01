package de.yurtemre.sonora.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.DurationFormat
import de.yurtemre.sonora.shared.model.SongMoment
import de.yurtemre.sonora.shared.model.SongShape
import de.yurtemre.sonora.shared.model.Waveform
import de.yurtemre.sonora.ui.theme.tabular
import kotlin.math.abs
import kotlin.math.max

internal val SongMoment.Kind.labelRes: Int get() = when (this) {
    SongMoment.Kind.Drop -> R.string.moment_drop
    SongMoment.Kind.Break -> R.string.moment_break
    SongMoment.Kind.Rise -> R.string.moment_rise
    SongMoment.Kind.Part -> R.string.moment_part
    SongMoment.Kind.Maybe -> R.string.moment_maybe
    SongMoment.Kind.Intro -> R.string.moment_intro
    SongMoment.Kind.Outro -> R.string.moment_outro
}

/** Why a song may show no moments (D-170). */
enum class MomentsStatus { Known, Analysing, Unreadable, NotAnalysed }

internal fun momentsStatus(shape: SongShape?, analysing: Boolean): MomentsStatus = when {
    shape != null && shape.points > 0 -> MomentsStatus.Known
    analysing -> MomentsStatus.Analysing
    shape != null && shape.moments.isEmpty() -> MomentsStatus.Unreadable
    else -> MomentsStatus.NotAnalysed
}

/** What the seek bar says instead of a moment; nothing about a song that is not analysed yet, the list explains it. */
internal val MomentsStatus.barRes: Int? get() = when (this) {
    MomentsStatus.Known -> R.string.moments_bar_none
    MomentsStatus.Analysing -> R.string.moments_bar_analysing
    MomentsStatus.Unreadable -> R.string.moments_bar_unreadable
    MomentsStatus.NotAnalysed -> null
}

/** Rounded, unlike the running time: a drop at 6:44.98 is at 6:45. */
internal fun momentTime(moment: SongMoment): String = DurationFormat.position(moment.positionMs + 500)

/** The moment to name under the bar: the next one, or the last once all have passed. */
internal fun momentToShow(moments: List<SongMoment>, positionMs: Long): SongMoment? =
    moments.firstOrNull { it.positionMs > positionMs } ?: moments.lastOrNull()

/**
 * Marks along the upper edge of the seek bar (D-167): an arrowhead at each drop, only its outline where the app is not sure, a dot at every
 * other moment, and a line along the intro and the outro (D-172).
 */
@Composable
internal fun MomentMarks(moments: List<SongMoment>, durationMs: Long, inset: Float) {
    val drops = MaterialTheme.colorScheme.primary
    val others = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.fillMaxSize()) {
        if (durationMs <= 0) return@Canvas
        val usable = size.width - 2 * inset
        for (m in moments) {
            val x = inset + (m.positionMs.toFloat() / durationMs).coerceIn(0f, 1f) * usable
            if (m.kind == SongMoment.Kind.Intro || m.kind == SongMoment.Kind.Outro) {
                val end = if (m.kind == SongMoment.Kind.Intro) inset else size.width - inset
                drawLine(others, Offset(x, 4.dp.toPx()), Offset(end, 4.dp.toPx()), 1.5.dp.toPx(), StrokeCap.Round)
                continue
            }
            if (m.kind != SongMoment.Kind.Drop && m.kind != SongMoment.Kind.Maybe) {
                drawCircle(others, 1.75.dp.toPx(), Offset(x, 4.dp.toPx()))
                continue
            }
            val half = 4.5.dp.toPx()
            drawPath(
                Path().apply {
                    moveTo(x - half, 0f)
                    lineTo(x + half, 0f)
                    lineTo(x, 7.dp.toPx())
                    close()
                },
                drops,
                style = if (m.kind == SongMoment.Kind.Maybe) Stroke(1.25.dp.toPx()) else Fill,
            )
        }
    }
}

/** "Drop 6:45" between the two times; opens the list of all moments. */
@Composable
internal fun MomentLabel(moment: SongMoment, onClick: () -> Unit) =
    MomentLabel(stringResource(R.string.moment_label, stringResource(moment.kind.labelRes), momentTime(moment)), onClick)

/** The same place when there is no moment to name: [text] says why. */
@Composable
internal fun MomentLabel(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge.tabular(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClickLabel = stringResource(R.string.moments_open), role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp),
    )
}

private val BarWidth = 3.dp
private val BarStep = 5.dp

/**
 * The song itself as the track ([de.yurtemre.sonora.shared.model.SeekbarStyle.Waveform]): the height of a bar is the
 * loudness, its solid core the bass. [waveform] is asked for as many bars as fit. Bars next to the thumb are left out.
 */
@Composable
internal fun WaveformTrack(waveform: (Int) -> Waveform?, progress: () -> Float, inset: Float, played: Color, rest: Color, restCore: Color) {
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val usable = size.width - 2 * inset
            val step = BarStep.toPx()
            val count = (usable / step).toInt()
            val wave = if (count > 0) waveform(count) else null
            val tallest = 28.dp.toPx()
            val width = BarWidth.toPx()
            onDrawBehind {
                if (wave == null) return@onDrawBehind
                val thumb = inset + progress() * usable
                for (i in 0 until count) {
                    val x = inset + (i + 0.5f) * usable / count
                    if (abs(x - thumb) < 6.dp.toPx()) continue
                    val before = x < thumb
                    fun bar(share: Float, least: Float, color: Color) {
                        val h = max(share * tallest, least)
                        drawRoundRect(color, Offset(x - width / 2, (size.height - h) / 2), Size(width, h), CornerRadius(width / 2))
                    }
                    bar(wave.level[i], width, if (before) played.copy(alpha = 0.45f) else rest)
                    if (wave.bass[i] * tallest > width) bar(wave.bass[i], width, if (before) played else restCore)
                }
            }
        },
    )
}

/** What the previews in Settings show, which have no song to draw: a quiet start, a break and a drop. */
internal fun sampleWaveform(count: Int): Waveform {
    fun level(at: Float) = when {
        at < 0.12f -> 0.25f + at * 2
        at < 0.4f -> 0.7f
        at < 0.55f -> 0.3f + (at - 0.4f)
        at < 0.9f -> 0.95f
        else -> 0.95f - (at - 0.9f) * 7
    }
    val levels = FloatArray(count) { i -> level(i.toFloat() / count) * (0.8f + 0.2f * abs((i * 7 % 10) / 5f - 1f)) }
    return Waveform(levels, FloatArray(count) { i -> if (levels[i] > 0.5f) levels[i] * 0.6f else 0f })
}

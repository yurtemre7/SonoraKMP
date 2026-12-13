package de.yurtemre.sonora.ui.screens.nowplaying.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.audio.AbLoopState
import de.yurtemre.sonora.shared.library.DurationFormat
import de.yurtemre.sonora.ui.theme.tabular

/** Compact top-bar pill shown on Now Playing while point A or an A–B loop is active. */
@Composable
fun AbLoopBadge(loop: AbLoopState?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (loop == null) return
    val text = if (loop.endMs != null) {
        stringResource(R.string.ab_loop_badge_range, DurationFormat.position(loop.startMs), DurationFormat.position(loop.endMs!!))
    } else {
        stringResource(R.string.ab_loop_badge_a, DurationFormat.position(loop.startMs))
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = modifier,
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Rounded.Repeat, null, Modifier.size(14.dp))
            Text(text, style = MaterialTheme.typography.labelSmall.tabular())
        }
    }
}

/** Bottom sheet to set, fine-tune (±0.5 s), jump to, or clear an A–B section loop. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AbLoopSheet(
    loop: AbLoopState?,
    durationMs: Long,
    onSetA: (Long?) -> Unit,
    onSetB: (Long?) -> Unit,
    onSetRange: (Long, Long) -> Unit,
    onJumpTo: (Long) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.ab_loop_title), style = MaterialTheme.typography.titleLarge)
            val status = when {
                loop == null -> stringResource(R.string.ab_loop_status_off)
                loop.endMs == null -> stringResource(R.string.ab_loop_status_pending, DurationFormat.position(loop.startMs))
                else -> stringResource(
                    R.string.ab_loop_status_active,
                    DurationFormat.position(loop.startMs),
                    DurationFormat.position(loop.endMs!!),
                )
            }
            Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            EndpointRow(
                label = stringResource(R.string.ab_loop_point_a),
                timeText = loop?.let { DurationFormat.position(it.startMs) } ?: stringResource(R.string.ab_loop_unset),
                setLabel = stringResource(R.string.ab_loop_set_a),
                canNudge = loop != null,
                nudgeBackDesc = stringResource(R.string.ab_loop_nudge_a_back),
                nudgeForwardDesc = stringResource(R.string.ab_loop_nudge_a_forward),
                onSetNow = { onSetA(null) },
                onNudgeBack = {
                    val cur = loop ?: return@EndpointRow
                    val next = AbLoopState.nudgeA(cur, -AbLoopState.NUDGE_MS, durationMs)
                    if (next.endMs != null) onSetRange(next.startMs, next.endMs!!) else onSetA(next.startMs)
                },
                onNudgeForward = {
                    val cur = loop ?: return@EndpointRow
                    val next = AbLoopState.nudgeA(cur, AbLoopState.NUDGE_MS, durationMs)
                    if (next.endMs != null) onSetRange(next.startMs, next.endMs!!) else onSetA(next.startMs)
                },
            )

            EndpointRow(
                label = stringResource(R.string.ab_loop_point_b),
                timeText = loop?.endMs?.let(DurationFormat::position) ?: stringResource(R.string.ab_loop_unset),
                setLabel = stringResource(R.string.ab_loop_set_b),
                canNudge = loop?.endMs != null,
                nudgeBackDesc = stringResource(R.string.ab_loop_nudge_b_back),
                nudgeForwardDesc = stringResource(R.string.ab_loop_nudge_b_forward),
                onSetNow = { onSetB(null) },
                onNudgeBack = {
                    val cur = loop ?: return@EndpointRow
                    val next = AbLoopState.nudgeB(cur, -AbLoopState.NUDGE_MS, durationMs)
                    next.endMs?.let { onSetRange(next.startMs, it) }
                },
                onNudgeForward = {
                    val cur = loop ?: return@EndpointRow
                    val next = AbLoopState.nudgeB(cur, AbLoopState.NUDGE_MS, durationMs)
                    next.endMs?.let { onSetRange(next.startMs, it) }
                },
            )

            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { loop?.let { onJumpTo(it.startMs) } },
                    enabled = loop != null,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.ab_loop_jump_a))
                }
                FilledTonalButton(
                    onClick = { onClear(); onDismiss() },
                    enabled = loop != null,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.ab_loop_clear))
                }
            }
        }
    }
}

@Composable
private fun EndpointRow(
    label: String,
    timeText: String,
    setLabel: String,
    canNudge: Boolean,
    nudgeBackDesc: String,
    nudgeForwardDesc: String,
    onSetNow: () -> Unit,
    onNudgeBack: () -> Unit,
    onNudgeForward: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(timeText, style = MaterialTheme.typography.titleMedium.tabular())
            }
            if (canNudge) {
                TextButton(
                    onClick = onNudgeBack,
                    modifier = Modifier.semantics { contentDescription = nudgeBackDesc },
                ) {
                    Text(stringResource(R.string.ab_loop_nudge_back))
                }
                TextButton(
                    onClick = onNudgeForward,
                    modifier = Modifier.semantics { contentDescription = nudgeForwardDesc },
                ) {
                    Text(stringResource(R.string.ab_loop_nudge_forward))
                }
            }
            FilledTonalButton(onClick = onSetNow) {
                Text(setLabel)
            }
        }
    }
}

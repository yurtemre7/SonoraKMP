package de.yurtemre.sonora.ui.screens.home.dashboard

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.repo.api.BackgroundWork
import de.yurtemre.sonora.ui.format.currentLocale
import de.yurtemre.sonora.ui.format.percentText
import de.yurtemre.sonora.ui.screens.home.stageLabel
import de.yurtemre.sonora.ui.theme.tabular
import java.text.NumberFormat

/**
 * "Scan library" tile. It keeps one container colour (secondary container, readable in light and dark and distinct
 * from the primary Shuffle tile) while idle and while scanning, so nothing jumps. While [isSyncing] it shows the exact
 * state: percentage of the running stage, the stage name, "done of total", a bar, and the other stages running in
 * parallel. Disabled while scanning so a second scan can't be started.
 */
@Composable
fun ScanLibraryCta(
    isSyncing: Boolean,
    tasks: List<BackgroundWork>,
    onScan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
            onScan()
        },
        enabled = !isSyncing,
        modifier = modifier,
        shape = HomeCtaShape,
        color = scheme.secondaryContainer,
        contentColor = scheme.onSecondaryContainer,
    ) {
        val work = tasks.firstOrNull()
        Column(
            Modifier.heightIn(min = HOME_CTA_MIN_HEIGHT).padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                    Crossfade(targetState = isSyncing, label = "scanCtaIcon") { busy ->
                        if (busy) ScanRing(work)
                        else Icon(Icons.Rounded.Sync, null, Modifier.size(32.dp))
                    }
                }
                Spacer(Modifier.weight(1f))
                if (isSyncing && work != null && !work.isIndeterminate) {
                    Text(
                        percentText(work.fraction, currentLocale()),
                        style = MaterialTheme.typography.titleLarge.tabular(),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (isSyncing) ScanProgress(work, tasks.drop(1)) else {
                Text(
                    stringResource(R.string.home_card_scan),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val BackgroundWork.fraction: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)

@Composable
private fun ScanRing(work: BackgroundWork?) {
    val color = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.18f)
    if (work == null || work.isIndeterminate) {
        CircularProgressIndicator(Modifier.size(32.dp), color = color, trackColor = track, strokeWidth = 3.dp)
    } else {
        val fraction by animateFloatAsState(work.fraction, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "scanRing")
        CircularProgressIndicator({ fraction }, Modifier.size(32.dp), color = color, trackColor = track, strokeWidth = 3.dp)
    }
}

@Composable
private fun ScanProgress(work: BackgroundWork?, others: List<BackgroundWork>) {
    val scheme = MaterialTheme.colorScheme
    val numbers = NumberFormat.getIntegerInstance()
    val label = work?.let { stageLabel(it.stage) } ?: stringResource(R.string.home_card_scanning)
    val exact = work?.takeUnless { it.isIndeterminate }
        ?.let { stringResource(R.string.home_scan_count, numbers.format(it.done), numbers.format(it.total)) }
    Column(
        Modifier.clearAndSetSemantics { contentDescription = listOfNotNull(label, exact).joinToString(", ") },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (exact != null) Text(exact, style = MaterialTheme.typography.labelMedium.tabular(), maxLines = 1)
        val barModifier = Modifier.fillMaxWidth().height(6.dp)
        val track = scheme.onSecondaryContainer.copy(alpha = 0.18f)
        if (work == null || work.isIndeterminate) {
            LinearProgressIndicator(barModifier, color = scheme.primary, trackColor = track)
        } else {
            val fraction by animateFloatAsState(work.fraction, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "scanBar")
            LinearProgressIndicator({ fraction }, barModifier, color = scheme.primary, trackColor = track, gapSize = 0.dp, drawStopIndicator = {})
        }
        if (others.isNotEmpty()) {
            Text(
                others.map { stageLabel(it.stage) }.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

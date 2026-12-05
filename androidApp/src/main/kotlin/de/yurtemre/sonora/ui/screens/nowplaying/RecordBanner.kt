package de.yurtemre.sonora.ui.screens.nowplaying

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.RecordModeController
import de.yurtemre.sonora.shared.record.RecordSide
import de.yurtemre.sonora.shared.record.RecordView
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.theme.SleeveRowShape
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.koin.compose.koinInject

/** The localized "Side A" / "Side B" label. */
@Composable
fun recordSideLabel(side: RecordSide): String =
    stringResource(if (side == RecordSide.A) R.string.record_side_a else R.string.record_side_b)

/**
 * Record mode on Now Playing: a small label for the side and track ("Side A · 2 of 5") and, when Side A has just
 * ended, a dismissible "Flip the record" card. Draws nothing unless an album was started with "Play as record"
 * and is still the loaded queue.
 */
@Composable
fun RecordBanner(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    controller: RecordModeController = koinInject(),
    settings: SettingsRepository = koinInject(),
) {
    val view by controller.view.collectAsStateWithLifecycle()
    val v = view ?: return
    val pauses by remember(settings) { settings.settings.map { it.recordFlipPause }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(false)
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SideChip(v)
        if (v.flipPending) FlipCard(
            pauses = pauses,
            isPlaying = isPlaying,
            onPlay = controller::playSideB,
            onDismiss = controller::dismissFlip,
        )
    }
}

@Composable
private fun SideChip(v: RecordView) {
    val cs = MaterialTheme.colorScheme
    Text(
        stringResource(R.string.record_side_position, recordSideLabel(v.side), v.trackOnSide, v.tracksOnSide),
        style = MaterialTheme.typography.labelLarge.merge(TextStyle(fontFeatureSettings = "tnum")),
        color = cs.onSecondaryContainer,
        modifier = Modifier.background(cs.secondaryContainer, SleeveRowShape).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun FlipCard(pauses: Boolean, isPlaying: Boolean, onPlay: () -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = cs.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Album, null, tint = cs.onSecondaryContainer, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                Text(stringResource(R.string.record_flip_title), style = MaterialTheme.typography.titleSmall, color = cs.onSecondaryContainer)
                Text(
                    stringResource(if (pauses) R.string.record_flip_body_pause else R.string.record_flip_body),
                    style = MaterialTheme.typography.bodySmall, color = cs.onSecondaryContainer,
                )
            }
            // While the flip pause is running, start Side B right away.
            if (pauses && !isPlaying) TextButton(onClick = onPlay, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.record_flip_play), color = cs.onSecondaryContainer)
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, stringResource(R.string.record_flip_dismiss), tint = cs.onSecondaryContainer)
            }
        }
    }
}

package de.yurtemre.sonora.ui.screens.nowplaying.sheets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowDown
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OutlinedFlag
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.DurationFormat
import de.yurtemre.sonora.shared.model.SongMoment
import de.yurtemre.sonora.shared.repo.api.SongShapeRepository
import de.yurtemre.sonora.loudness.PlayingSongAnalysis
import de.yurtemre.sonora.ui.components.MomentsStatus
import de.yurtemre.sonora.ui.components.SonoraSheet
import de.yurtemre.sonora.ui.components.momentsStatus
import de.yurtemre.sonora.ui.components.labelRes
import de.yurtemre.sonora.ui.components.momentTime
import de.yurtemre.sonora.ui.screens.nowplaying.NowPlayingViewModel
import de.yurtemre.sonora.ui.theme.tabular
import kotlin.math.abs
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

internal val SongMoment.Kind.icon: ImageVector get() = when (this) {
    SongMoment.Kind.Drop -> Icons.Rounded.KeyboardDoubleArrowDown
    SongMoment.Kind.Break -> Icons.AutoMirrored.Rounded.TrendingDown
    SongMoment.Kind.Rise -> Icons.AutoMirrored.Rounded.TrendingUp
    SongMoment.Kind.Part -> Icons.Rounded.MusicNote
    SongMoment.Kind.Maybe -> Icons.AutoMirrored.Rounded.HelpOutline
    SongMoment.Kind.Intro -> Icons.AutoMirrored.Rounded.Login
    SongMoment.Kind.Outro -> Icons.AutoMirrored.Rounded.Logout
}

/** Tapping "mark" on a moment that was found means that moment, not the instant of the tap. */
private const val SNAP_MS = 2_000L

/** [MomentsSheet] of the song that plays in [vm], for as long as it plays. */
@Composable
fun PlayingMomentsSheet(vm: NowPlayingViewModel, onDismiss: () -> Unit) {
    val player by vm.player.collectAsStateWithLifecycle()
    val song = player.currentSong ?: return
    val position by vm.positionMs.collectAsStateWithLifecycle()
    val repo = koinInject<SongShapeRepository>()
    val shape by remember(song.filePath, song.fileSize, song.lastModifiedMs) { repo.shape(song) }.collectAsStateWithLifecycle(null)
    val analysing by koinInject<PlayingSongAnalysis>().analysing.collectAsStateWithLifecycle()
    val clipStart = player.clipStartMs.coerceAtLeast(0L)
    val scope = rememberCoroutineScope()
    MomentsSheet(
        moments = remember(shape, clipStart, player.durationMs) { shape?.momentsIn(clipStart, player.durationMs).orEmpty() },
        status = momentsStatus(shape, analysing == song.filePath),
        positionMs = position,
        onJump = vm::seekTo,
        onSetDrop = { at, isDrop -> scope.launch { repo.setDrop(song, clipStart + at, isDrop) } },
        onSetEnd = { kind, at ->
            scope.launch { if (kind == SongMoment.Kind.Intro) repo.setIntroEnd(song, at?.plus(clipStart)) else repo.setOutroStart(song, at?.plus(clipStart)) }
        },
        onDismiss = onDismiss,
    )
}

/**
 * All moments of the playing song (D-167). A tap plays from there and leaves the list open, to try the next one. The flag
 * says what is a drop, and the button marks one at [positionMs]; where the app is not sure, it asks. [onSetEnd] moves the
 * end of the intro or the start of the outro there, or takes it away with null (D-172).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MomentsSheet(
    moments: List<SongMoment>,
    status: MomentsStatus,
    positionMs: Long,
    onJump: (Long) -> Unit,
    onSetDrop: (positionMs: Long, isDrop: Boolean) -> Unit,
    onSetEnd: (kind: SongMoment.Kind, positionMs: Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    SonoraSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        MomentsContent(moments, status, positionMs, onJump, onSetDrop, onSetEnd)
    }
}

@Composable
internal fun ColumnScope.MomentsContent(
    moments: List<SongMoment>,
    status: MomentsStatus,
    positionMs: Long,
    onJump: (Long) -> Unit,
    onSetDrop: (positionMs: Long, isDrop: Boolean) -> Unit,
    onSetEnd: (kind: SongMoment.Kind, positionMs: Long?) -> Unit,
) {
    Text(
        stringResource(R.string.moments_title),
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() },
    )
    Text(
        stringResource(
            when {
                moments.any { it.kind == SongMoment.Kind.Drop || it.kind == SongMoment.Kind.Maybe } -> R.string.moments_hint
                status == MomentsStatus.Known -> R.string.moments_hint_no_drop
                status == MomentsStatus.Analysing -> R.string.moments_hint_analysing
                status == MomentsStatus.Unreadable -> R.string.moments_hint_unreadable
                else -> R.string.moments_hint_not_analysed
            },
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 8.dp),
    )
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
        for (m in moments) MomentRow(m, onJump, onSetDrop, onSetEnd)
    }
    // Close to a moment that was found, that one is meant.
    val here = moments.firstOrNull { abs(it.positionMs - positionMs) <= SNAP_MS }?.positionMs ?: positionMs
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 16.dp, bottom = 8.dp).navigationBarsPadding()) {
        FilledTonalButton(onClick = { onSetDrop(here, true) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Flag, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.moments_mark_here, DurationFormat.position(positionMs)), style = MaterialTheme.typography.labelLarge.tabular())
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = { onSetEnd(SongMoment.Kind.Intro, here) }) { Text(stringResource(R.string.moments_intro_here)) }
            TextButton(onClick = { onSetEnd(SongMoment.Kind.Outro, here) }) { Text(stringResource(R.string.moments_outro_here)) }
        }
    }
}

@Composable
private fun MomentRow(
    m: SongMoment, onJump: (Long) -> Unit, onSetDrop: (Long, Boolean) -> Unit, onSetEnd: (SongMoment.Kind, Long?) -> Unit,
) {
    val isEnd = m.kind == SongMoment.Kind.Intro || m.kind == SongMoment.Kind.Outro
    val drop = m.kind == SongMoment.Kind.Drop
    val asks = m.kind == SongMoment.Kind.Maybe
    val color = if (drop || asks) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    ListItem(
        headlineContent = {
            Text(stringResource(m.kind.labelRes), style = if (drop || asks) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge)
        },
        supportingContent = if (!asks) null else ({
            Column {
                Text(stringResource(R.string.moments_ask))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { onSetDrop(m.positionMs, true) }) { Text(stringResource(R.string.moments_yes)) }
                    TextButton(onClick = { onSetDrop(m.positionMs, false) }) { Text(stringResource(R.string.moments_no)) }
                }
            }
        }),
        leadingContent = { Icon(m.kind.icon, null, tint = color) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(momentTime(m), style = MaterialTheme.typography.labelLarge.tabular(), color = color)
                if (isEnd) IconButton(onClick = { onSetEnd(m.kind, null) }) {
                    Icon(Icons.Rounded.Close, stringResource(if (m.kind == SongMoment.Kind.Intro) R.string.moments_no_intro else R.string.moments_no_outro))
                } else if (!asks) IconToggleButton(checked = drop, onCheckedChange = { onSetDrop(m.positionMs, it) }) {
                    Icon(
                        if (drop) Icons.Rounded.Flag else Icons.Rounded.OutlinedFlag,
                        stringResource(R.string.moments_flag, momentTime(m)),
                    )
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .clickable(onClickLabel = stringResource(R.string.moments_play_from), role = Role.Button) { onJump(m.positionMs) }
            .padding(horizontal = 8.dp),
    )
}

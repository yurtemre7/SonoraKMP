package de.yurtemre.sonora.ui.screens.stats

import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.AudioChain
import de.yurtemre.sonora.playback.PlayerFactory
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.library.DuplicatePicker
import de.yurtemre.sonora.shared.library.DuplicateSignal
import de.yurtemre.sonora.shared.library.LedgerFinding
import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.format.DurationFormat
import de.yurtemre.sonora.ui.format.currentLocale
import de.yurtemre.sonora.ui.format.fileSizeText
import java.io.File
import java.util.Locale
import kotlinx.coroutines.delay
import org.koin.compose.koinInject

/**
 * Interactive bottom sheet for comparing duplicate copies: lets the user preview and scrub each version back-to-back
 * without disturbing their main playback queue, explicitly choose which copies to delete (or mark "Not a duplicate"),
 * and move selected copies to Recently deleted.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicateResolveSheet(
    finding: LedgerFinding,
    onDelete: (List<Song>) -> Unit,
    onIgnore: () -> Unit,
    onDismiss: () -> Unit,
    playback: PlaybackConnection = koinInject(),
) {
    val context = LocalContext.current
    val ordered = remember(finding.songs) { DuplicatePicker.sortedBestFirst(finding.songs) }
    val recommendedId = remember(ordered) { ordered.firstOrNull()?.id }
    val lowerQualityIds = remember(finding.songs) { DuplicatePicker.defaultDeleteIds(finding.songs) }
    // Explicit user choice: start with nothing selected so the user picks which copies to delete.
    var selectedIds by remember(finding.key, finding.songs) { mutableStateOf(emptySet<Long>()) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // Dedicated short-lived preview player so A/B listening doesn't overwrite the user's main queue
    // and never holds a file handle after the sheet closes or before deletion.
    val previewPlayer = remember(context) {
        PlayerFactory.create(context.applicationContext, handleAudioFocus = true, chain = AudioChain())
    }
    var previewSongId by remember(finding.key) { mutableStateOf<Long?>(null) }
    var isPlaying by remember(finding.key) { mutableStateOf(false) }
    var positionMs by remember(finding.key) { mutableLongStateOf(0L) }
    var durationMs by remember(finding.key) { mutableLongStateOf(0L) }

    DisposableEffect(previewPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val d = previewPlayer.duration
                    if (d > 0L) durationMs = d
                } else if (playbackState == Player.STATE_ENDED) {
                    isPlaying = false
                    positionMs = 0L
                    previewPlayer.seekTo(0L)
                    previewPlayer.playWhenReady = false
                }
            }
        }
        previewPlayer.addListener(listener)
        onDispose {
            previewPlayer.removeListener(listener)
            previewPlayer.stop()
            previewPlayer.release()
        }
    }

    LaunchedEffect(previewPlayer, isPlaying, previewSongId) {
        while (isPlaying && previewSongId != null) {
            positionMs = previewPlayer.currentPosition.coerceAtLeast(0L)
            val d = previewPlayer.duration
            if (d > 0L) durationMs = d
            delay(200L)
        }
    }

    fun togglePreview(song: Song) {
        if (previewSongId == song.id) {
            if (previewPlayer.isPlaying) {
                previewPlayer.pause()
            } else {
                playback.pause()
                previewPlayer.play()
            }
            return
        }
        // Preserve playback position (> 1s) when switching between versions for instant A/B comparison.
        val resumeAt = if (previewSongId != null && previewPlayer.currentPosition > 1_000L) {
            previewPlayer.currentPosition.coerceAtMost((song.durationMs - 1_000L).coerceAtLeast(0L))
        } else {
            0L
        }
        playback.pause()
        previewSongId = song.id
        positionMs = resumeAt
        durationMs = song.durationMs.coerceAtLeast(0L)
        previewPlayer.setMediaItem(previewMediaItem(song), resumeAt)
        previewPlayer.prepare()
        previewPlayer.play()
    }

    fun seekPreview(targetMs: Long) {
        positionMs = targetMs
        previewPlayer.seekTo(targetMs)
    }

    val matchReasonText = formatMatchReasons(finding.details)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = finding.subject,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (finding.artist.isNotBlank()) {
                    Text(
                        text = finding.artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (matchReasonText != null) {
                    Text(
                        text = stringResource(R.string.duplicates_matched_by, matchReasonText),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.duplicates_sheet_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            if (lowerQualityIds.isNotEmpty() && selectedIds != lowerQualityIds) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = { selectedIds = lowerQualityIds }) {
                        Text(stringResource(R.string.duplicates_select_lower_quality))
                    }
                }
            } else {
                Spacer(Modifier.height(12.dp))
            }
            HorizontalDivider()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
            ) {
                for (song in ordered) {
                    val checked = song.id in selectedIds
                    val isActivePreview = previewSongId == song.id
                    DuplicateCopyRow(
                        song = song,
                        checked = checked,
                        isRecommended = song.id == recommendedId,
                        isActivePreview = isActivePreview,
                        isPlaying = isActivePreview && isPlaying,
                        positionMs = if (isActivePreview) positionMs else 0L,
                        durationMs = if (isActivePreview && durationMs > 0L) durationMs else song.durationMs,
                        onToggleSelect = {
                            selectedIds = if (checked) selectedIds - song.id else selectedIds + song.id
                        },
                        onTogglePlay = { togglePreview(song) },
                        onSeek = ::seekPreview,
                    )
                }
            }

            if (ordered.isNotEmpty() && selectedIds.size == ordered.size) {
                Text(
                    text = stringResource(R.string.duplicates_all_selected_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }

            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = {
                        previewPlayer.stop()
                        onIgnore()
                    },
                ) {
                    Text(stringResource(R.string.duplicates_not_duplicate))
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.duplicates_cancel))
                }
                Button(
                    onClick = {
                        previewPlayer.stop()
                        previewPlayer.clearMediaItems()
                        val toDelete = ordered.filter { it.id in selectedIds }
                        onDelete(toDelete)
                        onDismiss()
                    },
                    enabled = selectedIds.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.duplicates_delete_action, selectedIds.size))
                }
            }
        }
    }
}

@Composable
private fun formatMatchReasons(signals: List<String>): String? {
    if (signals.isEmpty()) return null
    val labels = signals.mapNotNull { signal ->
        when (signal) {
            DuplicateSignal.EXACT_FILE -> stringResource(R.string.duplicates_signal_exact_file)
            DuplicateSignal.METADATA_DURATION -> stringResource(R.string.duplicates_signal_metadata_duration)
            DuplicateSignal.SAME_ALBUM -> stringResource(R.string.duplicates_signal_same_album)
            DuplicateSignal.LOUDNESS -> stringResource(R.string.duplicates_signal_loudness)
            DuplicateSignal.TEMPO -> stringResource(R.string.duplicates_signal_tempo)
            else -> null
        }
    }
    return labels.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/** A MediaItem for a short-lived preview player (file URI when readable, else the MediaStore URI). */
internal fun previewMediaItem(song: Song): MediaItem {
    val file = File(song.filePath)
    val uri = if (file.canRead() || song.id <= 0L) Uri.fromFile(file)
    else ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.id)
    val builder = MediaItem.Builder().setUri(uri)
    if (song.clipStartMs != null || song.clipEndMs != null) {
        builder.setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(song.clipStartMs ?: 0L)
                .apply { song.clipEndMs?.let { setEndPositionMs(it) } }
                .build(),
        )
    }
    return builder.build()
}

@Composable
private fun DuplicateCopyRow(
    song: Song,
    checked: Boolean,
    isRecommended: Boolean,
    isActivePreview: Boolean,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onToggleSelect: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
) {
    val filename = song.filePath.substringAfterLast('/')
    val parentFolder = shortParentPath(song.filePath)
    val album = song.album.trim().takeUnless(Placeholders::isUnknownAlbum)
    val format = song.format?.takeIf { it.isNotBlank() }
        ?: filename.substringAfterLast('.', "").takeIf { it.isNotBlank() }
    val kbps = song.bitrate?.takeIf { it > 0 }?.let { if (it >= 10_000) it / 1000 else it }
    val locale = currentLocale()
    val sampleRateText = song.sampleRate?.takeIf { it > 0 }?.let { hz ->
        val khz = if (hz % 1000 == 0) (hz / 1000).toString() else String.format(locale, "%.1f", hz / 1000.0)
        stringResource(R.string.duplicates_sample_rate_khz, khz)
    }
    val size = song.fileSize?.takeIf { it > 0L }?.let { fileSizeText(it) }
    val duration = song.durationMs.takeIf { it > 0L }?.let { DurationFormat.clockMs(it) }
    val techLine = buildList {
        format?.let { add(it.uppercase(Locale.ROOT)) }
        kbps?.let { add(stringResource(R.string.sheets_info_bitrate_value, it)) }
        sampleRateText?.let { add(it) }
        size?.let { add(it) }
        duration?.let { add(it) }
    }.joinToString(" · ")
    val locationLine = buildList {
        album?.let { add(it) }
        if (parentFolder.isNotEmpty()) add(parentFolder)
    }.joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggleSelect() })
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Checkbox(checked = checked, onCheckedChange = null)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = filename,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isRecommended) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.duplicates_best_quality),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                if (locationLine.isNotEmpty()) {
                    Text(
                        text = locationLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (techLine.isNotEmpty()) {
                    Text(
                        text = techLine,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val playIcon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
            val playDesc = stringResource(
                if (isPlaying) R.string.duplicates_pause_desc else R.string.duplicates_play_desc,
                filename,
            )
            if (isActivePreview) {
                FilledTonalIconButton(onClick = onTogglePlay) {
                    Icon(playIcon, contentDescription = playDesc)
                }
            } else {
                IconButton(onClick = onTogglePlay) {
                    Icon(playIcon, contentDescription = playDesc)
                }
            }
        }

        if (isActivePreview && durationMs > 0L) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 44.dp, end = 8.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = DurationFormat.clockMs(positionMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val label = stringResource(R.string.seek_bar_label)
                val state = stringResource(R.string.seek_bar_state, DurationFormat.clockMs(positionMs), DurationFormat.clockMs(durationMs))
                Slider(
                    value = positionMs.coerceIn(0L, durationMs).toFloat(),
                    onValueChange = { onSeek(it.toLong()) },
                    valueRange = 0f..durationMs.toFloat(),
                    modifier = Modifier.weight(1f).semantics {
                        contentDescription = label
                        stateDescription = state
                    },
                )
                Text(
                    text = DurationFormat.clockMs(durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

internal fun shortParentPath(filePath: String): String {
    val normalized = filePath.replace('\\', '/')
    val dir = normalized.substringBeforeLast('/', "")
    if (dir.isEmpty()) return ""
    val stripped = dir
        .removePrefix("/storage/emulated/0/")
        .removePrefix("/storage/emulated/0")
        .removePrefix("/sdcard/")
        .removePrefix("/sdcard")
        .trimStart('/')
    val parts = stripped.split('/').filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> dir
        parts.size <= 3 -> parts.joinToString("/")
        else -> "…/${parts.takeLast(2).joinToString("/")}"
    }
}

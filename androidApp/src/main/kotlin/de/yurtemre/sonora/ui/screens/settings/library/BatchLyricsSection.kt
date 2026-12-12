package de.yurtemre.sonora.ui.screens.settings.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.lyrics.BatchLyricsFetcher
import de.yurtemre.sonora.lyrics.BatchLyricsProgress
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.ConfirmDialog
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import org.koin.compose.koinInject

/**
 * Settings row for batch-fetching missing lyrics from LRCLIB.
 * Shows live progress with a Stop button while running, an Online features shortcut when disabled,
 * or a confirmation dialog summarizing what metadata will be sent before starting.
 */
@Composable
fun BatchLyricsRow(
    songs: List<Song>,
    onlineLyricsAllowed: Boolean,
    onOpenOnlineSettings: () -> Unit,
    fetcher: BatchLyricsFetcher = koinInject(),
) {
    val progress by fetcher.progress.collectAsStateWithLifecycle()
    val missing by produceState<Int?>(null, songs, progress.running, onlineLyricsAllowed) {
        if (progress.running || !onlineLyricsAllowed) return@produceState
        value = fetcher.missingCount(songs)
    }
    var showConfirm by remember { mutableStateOf(false) }

    when {
        progress.running -> {
            Column(Modifier.fillMaxWidth()) {
                val subtitle = if (!progress.currentTitle.isNullOrBlank()) {
                    stringResource(
                        R.string.batch_lyrics_progress_with_title,
                        progress.done,
                        progress.total,
                        progress.found,
                        progress.currentTitle!!,
                    )
                } else {
                    stringResource(
                        R.string.batch_lyrics_progress,
                        progress.done,
                        progress.total,
                        progress.found,
                    )
                }
                SettingsRow(
                    title = stringResource(R.string.batch_lyrics_fetching_title),
                    subtitle = subtitle,
                    icon = Icons.Outlined.Lyrics,
                    trailing = {
                        TextButton(onClick = { fetcher.cancel() }) {
                            Text(stringResource(R.string.batch_lyrics_stop))
                        }
                    },
                )
                LinearProgressIndicator(
                    progress = { if (progress.total > 0) progress.done.toFloat() / progress.total else 0f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp),
                )
            }
        }
        !onlineLyricsAllowed -> {
            SettingsRow(
                title = stringResource(R.string.batch_lyrics_title),
                subtitle = stringResource(R.string.batch_lyrics_online_off),
                icon = Icons.Outlined.Lyrics,
                chevron = true,
                onClick = onOpenOnlineSettings,
            )
        }
        else -> {
            val count = missing
            val subtitle = when {
                progress.finished || progress.cancelled -> formatBatchSummary(progress)
                count == null -> null
                count == 0 -> stringResource(R.string.batch_lyrics_all_present)
                else -> pluralStringResource(R.plurals.batch_lyrics_missing_count, count, count)
            }
            SettingsRow(
                title = stringResource(R.string.batch_lyrics_title),
                subtitle = subtitle,
                icon = Icons.Outlined.Lyrics,
                enabled = (count ?: 0) > 0,
                onClick = { showConfirm = true },
            )
            if (showConfirm && count != null && count > 0) {
                ConfirmDialog(
                    title = stringResource(R.string.batch_lyrics_confirm_title),
                    message = pluralStringResource(R.plurals.batch_lyrics_confirm_message, count, count),
                    confirmLabel = stringResource(R.string.batch_lyrics_confirm_action),
                    onConfirm = { fetcher.start(songs) },
                    onDismiss = { showConfirm = false },
                )
            }
        }
    }
}

@Composable
private fun formatBatchSummary(progress: BatchLyricsProgress): String = when {
    progress.cancelled && progress.failed > 0 -> stringResource(
        R.string.batch_lyrics_summary_cancelled_with_failed,
        progress.found,
        progress.notFound,
        progress.failed,
    )
    progress.cancelled -> stringResource(
        R.string.batch_lyrics_summary_cancelled,
        progress.found,
        progress.notFound,
    )
    progress.failed > 0 -> stringResource(
        R.string.batch_lyrics_summary_with_failed,
        progress.found,
        progress.notFound,
        progress.failed,
    )
    else -> stringResource(
        R.string.batch_lyrics_summary,
        progress.found,
        progress.notFound,
    )
}

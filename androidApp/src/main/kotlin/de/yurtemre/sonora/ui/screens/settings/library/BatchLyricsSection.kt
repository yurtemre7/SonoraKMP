package de.yurtemre.sonora.ui.screens.settings.library

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.lyrics.BatchLyricsController
import de.yurtemre.sonora.lyrics.BatchLyricsText
import de.yurtemre.sonora.lyrics.LyricsRun
import de.yurtemre.sonora.permissions.MediaPermissions
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.ConfirmDialog
import de.yurtemre.sonora.ui.format.timeText
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import java.time.Instant
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * Settings row that downloads missing lyrics from LRCLIB (D-128): a confirmation that says what is sent, live progress
 * with Stop, why a run waits or is paused and how to go on, or a link to Online features while they are off.
 */
@Composable
fun BatchLyricsRow(
    songs: List<Song>,
    onlineLyricsAllowed: Boolean,
    onOpenOnlineSettings: () -> Unit,
    controller: BatchLyricsController = koinInject(),
) {
    val run by controller.run.collectAsStateWithLifecycle()
    val currentTitle by controller.currentTitle.collectAsStateWithLifecycle()
    val active = run?.active == true
    val missing by produceState<Int?>(null, songs, active, onlineLyricsAllowed) {
        if (active || !onlineLyricsAllowed) return@produceState
        value = controller.missingCount(songs)
    }
    var showConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Android 13+: the progress notification needs a permission, asked on Start. Denied: the download still runs.
    var notificationsDenied by rememberSaveable { mutableStateOf(false) }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsDenied = !granted
    }

    fun start() {
        scope.launch { controller.start(songs) }
        val permission = MediaPermissions.notifications ?: return
        if (MediaPermissions.hasNotifications(context)) {
            notificationsDenied = false
            return
        }
        try {
            notificationLauncher.launch(permission)
        } catch (_: ActivityNotFoundException) {
            notificationsDenied = true
        }
    }

    val current = run
    when {
        current != null && current.active -> {
            // Only a going run has a job to watch.
            val waitingFlow = remember(controller) { controller.waiting }
            val waiting by waitingFlow.collectAsStateWithLifecycle(false)
            ActiveRun(
                current, currentTitle, waiting,
                onStop = { scope.launch { controller.stop() } },
                onTryNow = { scope.launch { controller.tryNow() } },
                onUseMobileData = { scope.launch { controller.useMobileData() } },
            )
            if (notificationsDenied) SettingsNote(stringResource(R.string.batch_lyrics_notifications_off))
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
            val countText = when (count) {
                null -> null
                0 -> stringResource(R.string.batch_lyrics_all_present)
                else -> pluralStringResource(R.plurals.batch_lyrics_missing_count, count, count)
            }
            val summary = current?.let { BatchLyricsText.summary(LocalResources.current, it) }
            SettingsRow(
                title = stringResource(R.string.batch_lyrics_title),
                subtitle = listOfNotNull(summary, countText).joinToString("\n").ifEmpty { null },
                icon = Icons.Outlined.Lyrics,
                enabled = (count ?: 0) > 0,
                onClick = { showConfirm = true },
            )
            if (showConfirm && count != null && count > 0) {
                ConfirmDialog(
                    title = stringResource(R.string.batch_lyrics_confirm_title),
                    message = pluralStringResource(R.plurals.batch_lyrics_confirm_message, count, count),
                    confirmLabel = stringResource(R.string.batch_lyrics_confirm_action),
                    onConfirm = { start() },
                    onDismiss = { showConfirm = false },
                )
            }
        }
    }
}

@Composable
internal fun ActiveRun(
    run: LyricsRun,
    currentTitle: String?,
    waiting: Boolean,
    onStop: () -> Unit,
    onTryNow: () -> Unit,
    onUseMobileData: () -> Unit,
) {
    val res = LocalResources.current
    val pausedUntil = run.pausedUntilMs
    val state = when {
        pausedUntil != null -> stringResource(R.string.batch_lyrics_paused, timeText(Instant.ofEpochMilli(pausedUntil)))
        waiting -> BatchLyricsText.waiting(res, run)
        else -> currentTitle?.takeIf { it.isNotBlank() }
    }
    Column(Modifier.fillMaxWidth()) {
        SettingsRow(
            title = stringResource(if (pausedUntil != null) R.string.batch_lyrics_paused_title else R.string.batch_lyrics_fetching_title),
            subtitle = listOfNotNull(BatchLyricsText.progress(res, run), state).joinToString("\n"),
            icon = Icons.Outlined.Lyrics,
        )
        LinearProgressIndicator(
            progress = { if (run.total > 0) run.position.toFloat() / run.total else 0f },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            if (pausedUntil != null) {
                TextButton(onClick = onTryNow) { Text(stringResource(R.string.lyrics_try_now)) }
            } else if (waiting && !run.mobileData) {
                TextButton(onClick = onUseMobileData) { Text(stringResource(R.string.batch_lyrics_use_mobile_data)) }
            }
            TextButton(onClick = onStop) { Text(stringResource(R.string.batch_lyrics_stop)) }
        }
    }
}

package de.yurtemre.sonora.update

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import de.yurtemre.sonora.ui.screens.update.UpdateDialog

/**
 * Place once in the app shell after the gate is Ready (UPD-05): runs the throttled automatic check on cold start and
 * shows the update dialog at most once per version per process. Also hosts the dialog opened from the Info tile and the
 * download/install progress; re-checks the unknown-sources permission on resume and launches pending PackageInstaller
 * confirmations only while the Activity is resumed so Android 10+/37 BAL never drops them.
 */
@Composable
fun UpdatePromptHost() {
    // No parameters: the host always skips when the app shell recomposes (playback state changes), so the dialog
    // only recomposes for its own state.
    val viewModel = rememberUpdateViewModel()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(Unit) { viewModel.autoCheckIfDue() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onResume() }
    LaunchedEffect(lifecycleOwner, context) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            InstallResultBus.pendingConfirmation.collect { pending ->
                if (pending == null) return@collect
                val consumed = InstallResultBus.consumeConfirmation(pending.sessionId) ?: return@collect
                if (context !is Activity) consumed.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(consumed.intent) }
                    .onFailure {
                        InstallResultBus.post(
                            consumed.sessionId,
                            InstallResult.Other(PackageInstaller.STATUS_FAILURE, it.message),
                        )
                    }
            }
        }
    }
    val prompt by viewModel.prompt.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    prompt?.let { update ->
        UpdateDialog(
            update = update,
            state = state,
            installSupported = viewModel.installSupported,
            onDismiss = viewModel::dismissPrompt,
            onInstall = { viewModel.downloadAndInstall(update) },
            onCancel = viewModel::cancelDownload,
            onRetry = viewModel::retry,
            onOpenPermissionSettings = viewModel::openPermissionSettings,
        )
    }
}

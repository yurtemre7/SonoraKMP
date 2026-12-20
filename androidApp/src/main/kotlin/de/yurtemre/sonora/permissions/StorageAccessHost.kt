package de.yurtemre.sonora.permissions

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import de.yurtemre.sonora.R

/**
 * State of the write access the file actions need. [request] shows the in-app rationale first; "Continue" jumps to the
 * system "All files access" page (Android 11+) or asks for WRITE_EXTERNAL_STORAGE (API 24 to 29). [granted] follows the
 * system: it is re-read every time the app resumes, so coming back from settings updates it.
 */
@Stable
class StorageAccessState internal constructor(initial: Boolean, private val waiting: MutableState<Boolean>) {
    var granted: Boolean by mutableStateOf(initial)
        internal set
    internal var rationaleVisible: Boolean by mutableStateOf(false)
    /** Saved with the screen: coming back from the settings page after process death still reports the result. */
    internal var waitingForSettings: Boolean
        get() = waiting.value
        set(value) { waiting.value = value }
    internal var launchLegacy: () -> Unit = {}

    /** Shows the rationale; a no-op when access is already granted. */
    fun request() {
        if (!granted) rationaleVisible = true
    }
}

/**
 * Remembers a [StorageAccessState]. [onResult] runs when the user returns from the system page or the permission
 * dialog: `granted` is false when they came back without granting (the actions stay disabled).
 * Call [StorageAccessRationale] once next to it.
 */
@Composable
fun rememberStorageAccess(onResult: (granted: Boolean) -> Unit = {}): StorageAccessState {
    val context = LocalContext.current
    val waiting = rememberSaveable { mutableStateOf(false) }
    val state = remember { StorageAccessState(StorageAccess.hasAccess(context), waiting) }
    val latest by rememberUpdatedState(onResult)
    val legacyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        state.granted = StorageAccess.hasAccess(context)
        latest(state.granted)
    }
    LifecycleResumeEffect(Unit) {
        state.granted = StorageAccess.hasAccess(context)
        if (state.waitingForSettings) {
            state.waitingForSettings = false
            latest(state.granted)
        }
        onPauseOrDispose { }
    }
    state.launchLegacy = { legacyLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
    return state
}

/** The rationale dialog of [state]: why the access is needed, then the system page. Declining changes nothing. */
@Composable
fun StorageAccessRationale(
    state: StorageAccessState,
    title: Int = R.string.storage_access_title,
    body: Int = R.string.storage_access_body,
    onDeclined: () -> Unit = {},
) {
    if (!state.rationaleVisible) return
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = { state.rationaleVisible = false; onDeclined() },
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(body)) },
        confirmButton = {
            TextButton(onClick = {
                state.rationaleVisible = false
                if (StorageAccess.needsSettingsPage) {
                    state.waitingForSettings = StorageAccess.openAllFilesSettings(context)
                } else {
                    state.launchLegacy()
                }
            }) { Text(stringResource(R.string.storage_access_continue)) }
        },
        dismissButton = {
            TextButton(onClick = { state.rationaleVisible = false; onDeclined() }) { Text(stringResource(R.string.storage_access_not_now)) }
        },
    )
}

package de.yurtemre.sonora.permissions

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import de.yurtemre.sonora.R
import de.yurtemre.sonora.platform.WriteGrant
import de.yurtemre.sonora.platform.rememberWriteGrant
import de.yurtemre.sonora.shared.fileops.AccessGrant

/**
 * D-121: the one way the tag editors (single, batch, album batch apply, repair) and the diagnostics screen ask for
 * what a file needs: All files access (main route, rationale first, re-checked on resume), the legacy WRITE dialog,
 * a folder pick with write access (also the one-tap upgrade of a read-only folder grant), a restart when the grant is
 * held but not effective, and the MediaStore write prompt (fallback only). [onChanged] runs whenever access may have
 * changed (back from settings, a folder picked, a prompt answered), so the caller re-resolves and continues.
 */
@Stable
class TagAccessFixer internal constructor(
    internal val storage: StorageAccessState,
    private val writeGrant: WriteGrant,
    private val pickTree: (Uri?) -> Unit,
) {
    internal var restartVisible by mutableStateOf(false)

    /** All files access (API 30+) or WRITE_EXTERNAL_STORAGE (API 24 to 29) is held. */
    val fileAccessGranted: Boolean get() = storage.granted

    /** Shows the All files rationale once when it is missing (API 30+), the up-front ask of the editors. */
    fun askUpFront() {
        if (Build.VERSION.SDK_INT >= 30 && !storage.granted) storage.request()
    }

    /** Asks for All files access (API 30+) or the legacy WRITE permission, rationale first. */
    fun requestFileAccess() = storage.request()

    /** Asks for [grant]. [tree]/[path] give the folder picker its start; [mediaUris] are the files a prompt covers. */
    fun fix(grant: AccessGrant, tree: Uri? = null, path: String? = null, mediaUris: List<Uri> = emptyList()) {
        when (grant) {
            AccessGrant.AllFiles, AccessGrant.LegacyWrite -> storage.request()
            AccessGrant.RestartToApply -> restartVisible = true
            AccessGrant.SafTree -> pickTree(FolderPicker.initialUri(tree, path))
            AccessGrant.MediaStoreWrite -> writeGrant.request(mediaUris)
        }
    }

    /** The MediaStore write prompts for [uris] (fallback while All files access is denied). */
    fun requestMediaWrite(uris: List<Uri>) = writeGrant.request(uris)
}

@Composable
fun rememberTagAccessFixer(
    onChanged: () -> Unit,
    onMediaGranted: () -> Unit = onChanged,
    onMediaDenied: () -> Unit = {},
    onMediaError: () -> Unit = {},
): TagAccessFixer {
    val context = LocalContext.current
    val changed by rememberUpdatedState(onChanged)
    val storage = rememberStorageAccess { changed() }
    val writeGrant = rememberWriteGrant(onGranted = onMediaGranted, onDenied = onMediaDenied, onError = onMediaError)
    val treeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) FolderPicker.persistWritable(context, uri)
        changed()
    }
    val pick = remember { { initial: Uri? -> runCatching { treeLauncher.launch(initial) }; Unit } }
    return remember(storage, writeGrant) { TagAccessFixer(storage, writeGrant, pick) }
}

/**
 * The fixer's dialogs: the All files rationale (tag wording, unless [allFilesTitle] / [allFilesBody] say otherwise) and "Restart to apply". Call once next to it.
 * [onDeclined] runs when the rationale or the restart is turned down (a pending edit is dropped then).
 */
@Composable
fun TagAccessDialogs(
    fixer: TagAccessFixer,
    allFilesTitle: Int = R.string.file_access_rationale_title,
    allFilesBody: Int = R.string.file_access_rationale_body,
    onDeclined: () -> Unit = {},
) {
    val context = LocalContext.current
    StorageAccessRationale(
        fixer.storage,
        title = if (Build.VERSION.SDK_INT >= 30) allFilesTitle else R.string.storage_access_title,
        body = if (Build.VERSION.SDK_INT >= 30) allFilesBody else R.string.storage_access_body,
        onDeclined = onDeclined,
    )
    if (fixer.restartVisible) {
        AlertDialog(
            onDismissRequest = { fixer.restartVisible = false; onDeclined() },
            title = { Text(stringResource(R.string.file_access_restart_title)) },
            text = { Text(stringResource(R.string.file_access_restart_body)) },
            confirmButton = {
                TextButton(onClick = { fixer.restartVisible = false; StorageAccess.restartApp(context) }) {
                    Text(stringResource(R.string.file_access_restart))
                }
            },
            dismissButton = {
                TextButton(onClick = { fixer.restartVisible = false; onDeclined() }) { Text(stringResource(R.string.storage_access_not_now)) }
            },
        )
    }
}

/** Remembers whether the up-front ask already ran for this sheet (saved across recreation). */
@Composable
fun rememberAskedUpFront() = rememberSaveable { mutableStateOf(false) }

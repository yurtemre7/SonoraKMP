package de.yurtemre.sonora.platform

import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.provider.MediaStore
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext

/**
 * The MediaStore system write prompts for URIs this process holds no grant for (D-121: only the fallback while All
 * files access is denied, never asked while it is held). API 30+: `createWriteRequest` in chunks; API 29: the first
 * file whose "rw" probe throws RecoverableSecurityException (one file per prompt). Throws when the system refuses to
 * build a request: the caller must report it, never write without the grant.
 */
object MediaStoreWriteRequests {
    /** URIs per write prompt: one request carries its URIs through binder, so huge batches are split. */
    const val CHUNK = 200

    private fun isMediaStore(uri: Uri): Boolean = uri.scheme == ContentResolver.SCHEME_CONTENT && uri.authority == MediaStore.AUTHORITY

    fun requests(context: Context, uris: List<Uri>, chunk: Int = CHUNK): List<IntentSender> {
        if (WriteAccess.allFilesGranted()) return emptyList()
        val media = uris.filter(::isMediaStore).distinct()
        if (Build.VERSION.SDK_INT >= 30) {
            val missing = media.filter {
                context.checkUriPermission(it, android.os.Process.myPid(), android.os.Process.myUid(), Intent.FLAG_GRANT_WRITE_URI_PERMISSION) !=
                    PackageManager.PERMISSION_GRANTED
            }
            return missing.chunked(chunk).map { MediaStore.createWriteRequest(context.contentResolver, it).intentSender }
        }
        if (Build.VERSION.SDK_INT == 29) {
            for (uri in media) {
                try {
                    context.contentResolver.openFileDescriptor(uri, "rw")?.close()
                } catch (e: RecoverableSecurityException) {
                    return listOf(e.userAction.actionIntent.intentSender)
                } catch (e: Exception) {
                    android.util.Log.w(WriteAccess.LOG_TAG, "MediaStore write probe failed for $uri: ${WriteAccess.describe(e)}")
                }
            }
        }
        return emptyList()
    }
}

/**
 * The one MediaStore write-grant flow (single editor, batch tag sheet, album batch apply, repair): every system prompt
 * a batch needs ([MediaStoreWriteRequests]: chunks of URIs on API 30+, one file per prompt on API 29), one after
 * the other, then [onGranted]. A refused prompt ends in [onDenied]; a request the system can't build ends in
 * [onError], never in a write without the grant: so does a result that arrives after process death (the targets are
 * gone) and, on API 29, files still ungranted after one prompt per file.
 */
class WriteGrant internal constructor() {
    internal var queue: ArrayDeque<IntentSender> = ArrayDeque()
    internal var targets: List<Uri> = emptyList()
    internal var prompts = 0
    internal var launchNext: () -> Unit = {}
    internal var start: (List<Uri>) -> Unit = {}

    fun request(uris: List<Uri>) = start(uris)
}

@Composable
fun rememberWriteGrant(onGranted: () -> Unit, onDenied: () -> Unit, onError: () -> Unit): WriteGrant {
    val context = LocalContext.current
    val granted by rememberUpdatedState(onGranted)
    val denied by rememberUpdatedState(onDenied)
    val error by rememberUpdatedState(onError)
    val grant = remember { WriteGrant() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode != Activity.RESULT_OK) {
            grant.queue.clear()
            denied()
        } else if (grant.queue.isNotEmpty()) {
            grant.launchNext()
        } else if (grant.targets.isEmpty()) {
            // The process died while the prompt was up: what was asked for is gone, so nothing may be written on it.
            error()
        } else if (Build.VERSION.SDK_INT < 30) {
            // API 29 asks per file: probe again for the next file that still needs a grant (bounded, never a loop).
            val next = try { MediaStoreWriteRequests.requests(context, grant.targets) } catch (t: Throwable) { android.util.Log.w(WriteAccess.LOG_TAG, "write request failed", t); null }
            when {
                next == null -> error()
                next.isEmpty() -> granted()
                grant.prompts > grant.targets.size -> error() // asked once per file and still not granted
                else -> { grant.queue.addAll(next); grant.launchNext() }
            }
        } else {
            granted()
        }
    }
    grant.launchNext = {
        val sender = grant.queue.removeFirst()
        grant.prompts++
        launcher.launch(IntentSenderRequest.Builder(sender).build())
    }
    grant.start = { uris ->
        grant.targets = uris
        grant.prompts = 0
        grant.queue.clear()
        val senders = try { MediaStoreWriteRequests.requests(context, uris) } catch (t: Throwable) { android.util.Log.w(WriteAccess.LOG_TAG, "write request failed", t); null }
        when {
            senders == null -> error()
            senders.isEmpty() -> granted()
            else -> { grant.queue.addAll(senders); grant.launchNext() }
        }
    }
    return grant
}

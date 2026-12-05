package de.yurtemre.sonora.ui.join

import android.Manifest
import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import de.yurtemre.sonora.R
import de.yurtemre.sonora.permissions.MediaPermissions
import de.yurtemre.sonora.ui.screens.devicesync.ActionsRow
import de.yurtemre.sonora.ui.screens.devicesync.ErrorNote
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import java.util.concurrent.Executors

/**
 * Scans a join QR code of [kind]. The camera permission is explained first (used only to scan, never to take or
 * save photos); when it is denied the screen explains and offers [onManual] (typing the 6-digit code). The camera
 * runs only while this screen is shown. [onLink] gets the first valid link of the right kind, once.
 */
@Composable
internal fun QrScanScreen(
    kind: JoinKind,
    onLink: (JoinLink) -> Unit,
    onManual: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(MediaPermissions.hasCamera(context)) }
    var denied by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<ScanError?>(null) }
    var done by remember { mutableStateOf(false) }
    val currentOnLink by rememberUpdatedState(onLink)

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok || MediaPermissions.hasCamera(context)
        denied = !granted
    }
    // Back from system settings with the camera allowed there.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (MediaPermissions.hasCamera(context)) { granted = true; denied = false }
    }

    SettingsScaffold(stringResource(R.string.qrjoin_scan_title), onBack) {
        when {
            granted -> {
                item(key = "preview") {
                    CameraPreview(
                        onText = { text ->
                            val link = JoinLink.parse(text)
                            when {
                                done -> Unit
                                link == null -> error = ScanError.Invalid
                                link.kind() != kind -> error = if (kind == JoinKind.Jam) ScanError.WrongIsSync else ScanError.WrongIsJam
                                else -> { done = true; currentOnLink(link) }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(16.dp).aspectRatio(1f).clip(MaterialTheme.shapes.large),
                    )
                }
                error?.let { e ->
                    item(key = "error") {
                        ErrorNote(
                            stringResource(
                                when (e) {
                                    ScanError.Invalid -> R.string.qrjoin_invalid
                                    ScanError.WrongIsSync -> R.string.qrjoin_wrong_sync
                                    ScanError.WrongIsJam -> R.string.qrjoin_wrong_jam
                                },
                            ),
                        )
                    }
                }
                item(key = "hint") { SettingsNote(stringResource(R.string.qrjoin_scan_hint)) }
                item(key = "manual") {
                    ActionsRow {
                        TextButton(onClick = onManual, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.qrjoin_enter_code))
                        }
                    }
                }
            }
            denied -> {
                item(key = "denied") { SettingsNote(stringResource(R.string.qrjoin_denied)) }
                item(key = "actions") {
                    ActionsRow {
                        OutlinedButton(
                            onClick = { MediaPermissions.openAppSettings(context) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.qrjoin_open_settings)) }
                        Button(onClick = onManual, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.qrjoin_enter_code))
                        }
                    }
                }
            }
            else -> {
                item(key = "rationale") { SettingsNote(stringResource(R.string.qrjoin_rationale)) }
                item(key = "actions") {
                    ActionsRow {
                        TextButton(onClick = onManual, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.qrjoin_enter_code))
                        }
                        Button(
                            onClick = {
                                try {
                                    launcher.launch(Manifest.permission.CAMERA)
                                } catch (_: ActivityNotFoundException) {
                                    denied = true
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.qrjoin_allow_camera)) }
                    }
                }
            }
        }
    }
}

private enum class ScanError { Invalid, WrongIsSync, WrongIsJam }

/**
 * Back camera preview plus a QR analyzer. Bound to the lifecycle only while this composable is shown and unbound
 * on dispose (and CameraX stops it with the activity), so the camera never runs in the background.
 */
@Composable
private fun CameraPreview(onText: (String) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnText by rememberUpdatedState(onText)
    val previewView = remember { PreviewView(context) }
    val description = stringResource(R.string.qrjoin_preview_desc)

    DisposableEffect(lifecycleOwner, previewView) {
        var provider: ProcessCameraProvider? = null
        var disposed = false
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (disposed) return@addListener
            val p = try {
                future.get()
            } catch (_: Exception) {
                return@addListener
            }
            provider = p
            val preview = Preview.Builder().build()
            preview.setSurfaceProvider(previewView.surfaceProvider)
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(analysisExecutor, QrAnalyzer { text -> mainExecutor.execute { if (!disposed) currentOnText(text) } })
            try {
                p.unbindAll()
                p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (_: Exception) {
                // No back camera or it is in use: the preview stays empty, the manual code still works.
            }
        }, mainExecutor)
        onDispose {
            disposed = true
            provider?.unbindAll()
            analysisExecutor.shutdown()
        }
    }

    AndroidView({ previewView }, modifier.semantics { contentDescription = description })
}

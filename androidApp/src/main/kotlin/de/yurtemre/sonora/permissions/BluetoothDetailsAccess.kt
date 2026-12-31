package de.yurtemre.sonora.permissions

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.BluetoothOutputInfo
import de.yurtemre.sonora.ui.components.DialogAction
import de.yurtemre.sonora.ui.components.SonoraDialog

/**
 * "Show Bluetooth details" (ROADMAP 34): BLUETOOTH_CONNECT is asked on API 31+ only when the user taps the row, with
 * an in-app rationale first. If it is denied nothing is shown and nothing else changes. [shown] flips to true when
 * the details may be displayed.
 */
@Stable
class BluetoothDetailsState internal constructor(private val hasPermission: () -> Boolean) {
    var shown by mutableStateOf(false)
        internal set
    internal var rationaleVisible by mutableStateOf(false)
    internal var launch: () -> Unit = {}

    fun request() {
        if (hasPermission()) shown = true else rationaleVisible = true
    }
}

@Composable
fun rememberBluetoothDetails(): BluetoothDetailsState {
    val context = LocalContext.current
    val state = remember { BluetoothDetailsState { BluetoothOutputInfo.hasPermission(context) } }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) state.shown = true
    }
    state.launch = { launcher.launch(Manifest.permission.BLUETOOTH_CONNECT) }
    return state
}

/** The rationale dialog of [state]; composes nothing while it is not needed. */
@Composable
fun BluetoothDetailsRationale(state: BluetoothDetailsState) {
    if (!state.rationaleVisible) return
    SonoraDialog(
        onDismissRequest = { state.rationaleVisible = false },
        title = { Text(stringResource(R.string.bt_details_rationale_title)) },
        text = { Text(stringResource(R.string.bt_details_rationale_body)) },
        confirm = DialogAction(stringResource(R.string.bt_details_rationale_continue)) {
            state.rationaleVisible = false
            state.launch()
        },
        dismiss = DialogAction(stringResource(R.string.storage_access_not_now)) { state.rationaleVisible = false },
    )
}

/** Label and value pairs for what Android reports about this output; never contains a codec name. */
fun BluetoothOutputInfo.detailRows(res: android.content.res.Resources, locale: java.util.Locale): List<Pair<String, String>> {
    val none = res.getString(R.string.bt_details_not_reported)
    return listOf(
        res.getString(R.string.bt_details_link) to res.getString(
            when {
                isLeAudio -> R.string.bt_details_link_le
                isHearingAid -> R.string.bt_details_link_hearing_aid
                else -> R.string.bt_details_link_a2dp
            },
        ),
        res.getString(R.string.bt_details_sample_rates) to
            sampleRates.takeIf { it.isNotEmpty() }?.let { BluetoothOutputInfo.formatRates(it, locale) }.orEmpty().ifEmpty { none },
        res.getString(R.string.bt_details_encodings) to encodings.joinToString(", ").ifEmpty { none },
        res.getString(R.string.bt_details_channels) to channelCounts.joinToString(", ").ifEmpty { none },
    )
}

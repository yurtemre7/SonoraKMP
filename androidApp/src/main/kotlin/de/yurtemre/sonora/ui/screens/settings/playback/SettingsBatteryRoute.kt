package de.yurtemre.sonora.ui.screens.settings.playback

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.screens.home.tabs.titleRes
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import kotlinx.coroutines.flow.catch

/**
 * Keep playback alive: whether the app is exempt from battery optimisation, a button for the system request, per-maker
 * steps (bundled text, no network) and a shortcut to the app's system settings. Nothing runs in the background.
 */
@Composable
fun SettingsBatteryRoute(onBack: () -> Unit) {
    val context = LocalContext.current
    var exempt by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    // The user comes back from the system dialog or settings: re-read the state.
    LifecycleResumeEffect(Unit) {
        exempt = isIgnoringBatteryOptimizations(context)
        onPauseOrDispose { }
    }
    val maker = remember { batteryMakerFor(Build.MANUFACTURER) }

    SettingsScaffold(stringResource(R.string.settings_battery_title), onBack) {
        settingsGroup("status_group", note = { stringResource(R.string.settings_battery_rationale) }) {
            row("status") {
                SettingsRow(
                    stringResource(R.string.settings_battery_status_title),
                    icon = Icons.Rounded.BatterySaver,
                    subtitle = stringResource(if (exempt) R.string.settings_battery_exempt else R.string.settings_battery_not_exempt),
                )
            }
        }
        item(key = "buttons") {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!exempt) {
                    FilledTonalButton({ requestExemption(context) }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.settings_battery_request))
                    }
                }
                OutlinedButton({ openAppSettings(context) }, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.settings_battery_open_app_settings))
                }
            }
        }
        settingsGroup("steps", { stringResource(R.string.settings_battery_steps_header, stringResource(maker.titleRes())) }) {
            batteryStepsFor(maker).forEachIndexed { i, step ->
                row("step_$i") { SettingsRow(stringResource(R.string.settings_battery_step, i + 1, stringResource(step))) }
            }
        }
    }
}

private fun isIgnoringBatteryOptimizations(context: Context): Boolean =
    (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isIgnoringBatteryOptimizations(context.packageName) == true

/** The system exemption dialog, or the battery optimisation list when no activity handles the request. */
private fun requestExemption(context: Context) {
    val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", context.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(request)
    } catch (_: ActivityNotFoundException) {
        startOrIgnore(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    } catch (_: SecurityException) {
        startOrIgnore(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }
}

private fun openAppSettings(context: Context) =
    startOrIgnore(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))

private fun startOrIgnore(context: Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
    }
}

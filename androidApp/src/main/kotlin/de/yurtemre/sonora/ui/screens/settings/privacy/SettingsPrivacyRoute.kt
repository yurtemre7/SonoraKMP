package de.yurtemre.sonora.ui.screens.settings.privacy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.settingsHeader

/** One card per use of the permissions in the manifest (SET-05); `PermissionCardsTest` keeps [permissions] complete. */
internal data class PrivacyCard(val key: String, val icon: ImageVector, val title: Int, val body: Int, val permissions: Set<String>)

internal val PermissionCards = listOf(
    PrivacyCard(
        "audio", Icons.Rounded.LibraryMusic, R.string.settings_perm_audio_title, R.string.settings_perm_audio_body,
        setOf("READ_MEDIA_AUDIO", "READ_EXTERNAL_STORAGE"),
    ),
    // Android 11+ / API 24-29: file actions, tags, saved lyrics and covers, only on request
    PrivacyCard(
        "files", Icons.Rounded.FolderOpen, R.string.settings_perm_files_title, R.string.settings_perm_files_body,
        setOf("MANAGE_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE"),
    ),
    PrivacyCard(
        "notifications", Icons.Rounded.NotificationsActive, R.string.settings_perm_notifications_title, R.string.settings_perm_notifications_body,
        setOf("POST_NOTIFICATIONS", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MEDIA_PLAYBACK"),
    ),
    // API 31+: only when the user taps Show Bluetooth details
    PrivacyCard(
        "bluetooth", Icons.Rounded.BluetoothAudio, R.string.settings_perm_bluetooth_title, R.string.settings_perm_bluetooth_body,
        setOf("BLUETOOTH_CONNECT"),
    ),
    PrivacyCard(
        "wake", Icons.Rounded.BatteryChargingFull, R.string.settings_perm_wake_title, R.string.settings_perm_wake_body,
        setOf("WAKE_LOCK"),
    ),
    PrivacyCard(
        "internet", Icons.Rounded.Public, R.string.settings_perm_internet_title, R.string.settings_perm_internet_body,
        setOf("INTERNET", "ACCESS_NETWORK_STATE"),
    ),
    // DSYNC-02/13
    PrivacyCard(
        "device_sync", Icons.Rounded.Devices, R.string.settings_perm_devicesync_title, R.string.settings_perm_devicesync_body,
        setOf("FOREGROUND_SERVICE_DATA_SYNC", "ACCESS_WIFI_STATE", "CHANGE_WIFI_MULTICAST_STATE", "ACCESS_LOCAL_NETWORK"),
    ),
    PrivacyCard(
        "jam", Icons.Rounded.Devices, R.string.settings_perm_jam_title, R.string.settings_perm_jam_body,
        setOf("ACCESS_LOCAL_NETWORK", "ACCESS_WIFI_STATE", "CHANGE_WIFI_MULTICAST_STATE", "FOREGROUND_SERVICE_MEDIA_PLAYBACK"),
    ),
    // QR join for Jam and Device sync, only while the scanner is open
    PrivacyCard(
        "camera", Icons.Rounded.PhotoCamera, R.string.settings_perm_camera_title, R.string.settings_perm_camera_body,
        setOf("CAMERA"),
    ),
    // Optional, only when requested from Keep playback alive
    PrivacyCard(
        "battery", Icons.Rounded.BatterySaver, R.string.settings_perm_battery_title, R.string.settings_perm_battery_body,
        setOf("REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"),
    ),
    // Wake-up alarm; SCHEDULE_EXACT_ALARM is for Android 12
    PrivacyCard(
        "alarm", Icons.Rounded.Alarm, R.string.settings_perm_alarm_title, R.string.settings_perm_alarm_body,
        setOf("USE_EXACT_ALARM", "SCHEDULE_EXACT_ALARM", "RECEIVE_BOOT_COMPLETED", "USE_FULL_SCREEN_INTENT"),
    ),
    PrivacyCard(
        "install", Icons.Rounded.InstallMobile, R.string.settings_perm_install_title, R.string.settings_perm_install_body,
        setOf("REQUEST_INSTALL_PACKAGES"),
    ),
)

@Composable
fun SettingsPrivacyRoute(onBack: () -> Unit) {
    SettingsScaffold(stringResource(R.string.settings_privacy_title), onBack) {
        item(key = "data") {
            InfoCard(Icons.Rounded.Security, R.string.settings_privacy_data_title, R.string.settings_privacy_data_body, emphasized = true)
        }
        settingsHeader("permissions") { stringResource(R.string.settings_section_permissions) }
        PermissionCards.forEach { card ->
            item(key = card.key) { InfoCard(card.icon, card.title, card.body) }
        }
        settingsHeader("your_data") { stringResource(R.string.settings_section_data) }
        item(key = "delete") {
            InfoCard(Icons.Rounded.DeleteSweep, R.string.settings_privacy_delete_title, R.string.settings_privacy_delete_body)
        }
    }
}

@Composable
private fun InfoCard(icon: ImageVector, title: Int, body: Int, emphasized: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).semantics(mergeDescendants = true) {},
        shape = MaterialTheme.shapes.large,
        color = if (emphasized) cs.primaryContainer else cs.surfaceContainerLow,
        contentColor = if (emphasized) cs.onPrimaryContainer else cs.onSurface,
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(icon, null, tint = if (emphasized) cs.onPrimaryContainer else cs.primary, modifier = Modifier.size(24.dp))
            Column(Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (emphasized) cs.onPrimaryContainer else cs.onSurfaceVariant,
                )
            }
        }
    }
}

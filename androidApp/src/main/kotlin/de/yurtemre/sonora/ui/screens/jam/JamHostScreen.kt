package de.yurtemre.sonora.ui.screens.jam

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.devicesync.DeviceSyncDiscovery
import de.yurtemre.sonora.jam.JamGuestUi
import de.yurtemre.sonora.jam.JamUiState
import de.yurtemre.sonora.ui.join.JoinLink
import de.yurtemre.sonora.ui.join.JoinQrCard
import de.yurtemre.sonora.ui.screens.devicesync.ActionsRow
import de.yurtemre.sonora.ui.screens.devicesync.DeviceSyncCard
import de.yurtemre.sonora.ui.screens.devicesync.ErrorNote
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.settingsHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The host's Jam: the code in large type (3+3, read digit by digit), how guests join (with this phone's address for
 * networks that hide it), the guests with a remove action each, live permissions, a new code (prominent once the
 * code is blocked) and End Jam. The screen may time out normally: the Jam runs in its foreground service.
 */
@Composable
internal fun JamHostScreen(
    state: JamUiState.Hosting,
    onKick: (JamGuestUi) -> Unit,
    onPassAux: (JamGuestUi) -> Unit,
    onTakeAux: () -> Unit,
    onCanAdd: (Boolean) -> Unit,
    onCanControl: (Boolean) -> Unit,
    onAllowFetch: (Boolean) -> Unit = {},
    onSongEffects: (Boolean) -> Unit = {},
    onNewCode: () -> Unit,
    onCommonGround: (Boolean) -> Unit,
    onQueueCommon: () -> Unit,
    onEnd: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    // Asked again and again while the screen shows: Wi-Fi may come back with another address, and nothing announces a hotspot.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lan by produceState<LanAddress?>(null) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = LanAddress(withContext(Dispatchers.IO) { DeviceSyncDiscovery(context).localIpv4() })
                delay(ADDRESS_CHECK_MS)
            }
        }
    }
    SettingsScaffold(stringResource(R.string.jam_title), onBack) {
        item(key = "code") { JamCodeCard(state.code) }
        if (state.codeExhausted) {
            item(key = "blocked") { ErrorNote(stringResource(R.string.jam_host_code_blocked)) }
            item(key = "new_code_prominent") {
                ActionsRow {
                    Button(onClick = onNewCode, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Rounded.Refresh, null)
                        Text(stringResource(R.string.jam_new_code))
                    }
                }
            }
        }
        item(key = "hint") { SettingsNote(stringResource(R.string.jam_host_hint)) }
        if (lan != null && lan?.ip == null) item(key = "no_wifi") { ErrorNote(stringResource(R.string.jam_host_no_wifi)) }
        lan?.ip?.let { address ->
            if (!state.codeExhausted) {
                item(key = "qr") { JoinQrCard(JoinLink.Jam(address, state.port, state.code), stringResource(R.string.qrjoin_jam_desc)) }
            }
            item(key = "address") { SettingsNote(stringResource(R.string.jam_host_address, "$address:${state.port}")) }
        }
        if (state.hostSpeedEffectActive) {
            item(key = "speed") { ErrorNote(stringResource(R.string.jam_speed_note)) }
        }

        settingsHeader("guests") { stringResource(R.string.jam_guests_header, state.guests.size) }
        if (state.guests.isEmpty()) {
            item(key = "no_guests") { SettingsNote(stringResource(R.string.jam_no_guests)) }
        }
        if (state.guests.isNotEmpty()) {
            item(key = "aux_hint") { SettingsNote(stringResource(R.string.jam_aux_hint)) }
        }
        state.guests.forEach { guest ->
            val hasAux = guest.id == state.auxGuestId
            item(key = "guest_${guest.id}") {
                SettingsRow(
                    guest.name,
                    icon = Icons.Rounded.Smartphone,
                    subtitle = if (hasAux) stringResource(R.string.jam_aux_holder) else null,
                    trailing = {
                        IconButton(onClick = { if (hasAux) onTakeAux() else onPassAux(guest) }) {
                            Icon(
                                Icons.Rounded.Headphones,
                                stringResource(if (hasAux) R.string.jam_aux_take_back else R.string.jam_aux_pass, guest.name),
                                tint = if (hasAux) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { onKick(guest) }) {
                            Icon(Icons.Rounded.PersonRemove, stringResource(R.string.jam_remove_guest, guest.name))
                        }
                    },
                )
            }
        }

        settingsHeader("permissions") { stringResource(R.string.jam_permissions_title) }
        item(key = "permissions") {
            JamPermissionRows(
                canAdd = state.settings.guestsCanAdd,
                onCanAdd = onCanAdd,
                canControl = state.settings.guestsCanControl,
                onCanControl = onCanControl,
                allowFetch = state.settings.allowGuestFetch,
                onAllowFetch = onAllowFetch,
                songEffects = state.settings.songEffects,
                onSongEffects = onSongEffects,
            )
        }

        commonGroundSection(state.commonGround, isHost = true, canQueue = true, onToggle = onCommonGround, onQueue = onQueueCommon)

        item(key = "actions") {
            ActionsRow {
                if (!state.codeExhausted) {
                    TextButton(onClick = onNewCode, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.jam_new_code))
                    }
                }
                OutlinedButton(
                    onClick = onEnd,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.jam_end)) }
            }
        }
    }
}

/** [ip] null = this phone is on no network that other phones can reach. */
private data class LanAddress(val ip: String?)

private const val ADDRESS_CHECK_MS = 3_000L

/** The code, large and monospaced in groups of three; TalkBack reads "Jam code 1 2 3 4 5 6". */
@Composable
private fun JamCodeCard(code: String) {
    val cs = MaterialTheme.colorScheme
    val spoken = stringResource(R.string.jam_code_a11y, spokenJamCode(code))
    DeviceSyncCard(color = cs.primaryContainer) {
        // One announcement for the whole card: "Jam code 1 2 3 4 5 6" (the title is part of it).
        Column(
            Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.jam_code_title), style = MaterialTheme.typography.labelLarge, color = cs.onPrimaryContainer)
            Text(
                formatJamCode(code),
                style = MaterialTheme.typography.displayLarge.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 4.sp,
                ),
                textAlign = TextAlign.Center,
                color = cs.onPrimaryContainer,
            )
        }
    }
}

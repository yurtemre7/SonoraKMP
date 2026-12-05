package de.yurtemre.sonora.ui.screens.settings.online

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.scrobble.ListenBrainzFlushWorker
import de.yurtemre.sonora.shared.scrobble.ConnectResult
import de.yurtemre.sonora.shared.scrobble.ListenBrainzScrobbler
import de.yurtemre.sonora.shared.scrobble.ScrobbleStatus
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler

private const val TOKEN_PAGE = "https://listenbrainz.org/settings/"

/**
 * Account block under the ListenBrainz switch: paste the user token, validate it, see the linked user name, the
 * number of queued listens, and disconnect (which deletes the token and the queue). [active] is true when the
 * global switch and the ListenBrainz switch are on; validating needs a request, so it is disabled otherwise.
 */
@Composable
fun ListenBrainzSection(active: Boolean) {
    val scrobbler: ListenBrainzScrobbler = koinInject()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var status by remember { mutableStateOf<ScrobbleStatus?>(null) }
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(active) { status = scrobbler.status() }

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val s = status
        if (s != null && s.connected) {
            Text(
                stringResource(
                    if (s.needsRelogin) R.string.lb_status_relogin else R.string.lb_status_linked, s.userName.orEmpty(),
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                pluralStringResource(R.plurals.lb_queued, s.queued, s.queued),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.queued > 0 && !s.needsRelogin) {
                    OutlinedButton(
                        enabled = active && !busy,
                        onClick = { ListenBrainzFlushWorker.schedule(context); message = R.string.lb_flush_scheduled },
                    ) { Text(stringResource(R.string.lb_send_now)) }
                }
                TextButton(
                    enabled = !busy,
                    onClick = {
                        scope.launch { scrobbler.disconnect(); status = scrobbler.status(); message = R.string.lb_disconnected }
                    },
                ) { Text(stringResource(R.string.lb_disconnect)) }
            }
        }
        if (s == null || !s.connected || s.needsRelogin) {
            OutlinedTextField(
                value = token, onValueChange = { token = it.trim() }, singleLine = true,
                label = { Text(stringResource(R.string.lb_token_label)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = active && !busy && token.isNotEmpty(),
                    onClick = {
                        busy = true; message = null
                        scope.launch {
                            val r = scrobbler.connect(token)
                            if (r is ConnectResult.Connected) token = ""
                            message = when (r) {
                                is ConnectResult.Connected -> R.string.lb_connected
                                ConnectResult.InvalidToken -> R.string.lb_invalid
                                ConnectResult.Disabled -> R.string.online_needs_global
                                ConnectResult.Failed -> R.string.lb_failed
                            }
                            status = scrobbler.status()
                            if (r is ConnectResult.Connected && status?.queued != 0) ListenBrainzFlushWorker.schedule(context)
                            busy = false
                        }
                    },
                ) { Text(stringResource(R.string.lb_validate)) }
                TextButton(onClick = { uriHandler.openUri(TOKEN_PAGE) }) { Text(stringResource(R.string.lb_get_token)) }
            }
        }
        message?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
        Text(
            stringResource(R.string.lb_what_is_sent),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

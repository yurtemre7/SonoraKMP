package de.yurtemre.sonora.ui.screens.devicesync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.devicesync.DeviceSyncState
import de.yurtemre.sonora.shared.devicesync.MixtapeLimits
import de.yurtemre.sonora.shared.devicesync.MixtapeSleeve
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold

/**
 * The typographic sleeve (D-102): title, note and "From <name>" set as plain text on a card. [fallbackTitle] (the
 * playlist name) stands in when the sender left the title empty. Never rendered as markup.
 */
@Composable
internal fun MixtapeSleeveCard(sleeve: MixtapeSleeve, fallbackTitle: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    DeviceSyncCard(modifier = modifier, color = cs.tertiaryContainer) {
        Text(
            sleeve.title.ifBlank { fallbackTitle },
            style = MaterialTheme.typography.headlineMedium,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            color = cs.onTertiaryContainer,
        )
        if (sleeve.note.isNotBlank()) {
            Text(
                sleeve.note,
                style = MaterialTheme.typography.bodyLarge,
                fontFamily = FontFamily.Serif,
                fontStyle = FontStyle.Italic,
                color = cs.onTertiaryContainer,
            )
        }
        if (sleeve.fromName.isNotBlank()) {
            Text(
                stringResource(R.string.mixtape_sleeve_from, sleeve.fromName),
                style = MaterialTheme.typography.labelLarge,
                color = cs.onTertiaryContainer,
            )
        }
    }
}

/** Receiver confirm screen: nothing is written until Receive. */
@Composable
internal fun DeviceSyncMixtapeOfferScreen(
    state: DeviceSyncState.MixtapeOffered,
    folderError: Boolean,
    snackbar: SnackbarHostState,
    onPickFolder: () -> Unit,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val summary = state.summary
    val canAccept = state.destination != null && state.fits
    SettingsScaffold(stringResource(R.string.settings_devicesync_title), onBack, snackbar) {
        item(key = "title") {
            SettingsRow(stringResource(R.string.mixtape_receive_title, state.offer.playlistName, state.senderName))
        }
        item(key = "sleeve") { MixtapeSleeveCard(state.offer.sleeve, state.offer.playlistName) }
        item(key = "summary") {
            SettingsNote(pluralStringResource(R.plurals.mixtape_receive_summary, summary.songCount, summary.songCount, summary.megabytes))
        }
        item(key = "destination") { DestinationCard(state.destination, folderError, onPickFolder) }
        if (state.outsideLibrary) item(key = "outside") { SettingsNote(stringResource(R.string.devicesync_outside_library)) }
        item(key = "space") {
            SettingsNote(spaceLine(context, summary.totalBytes + de.yurtemre.sonora.shared.devicesync.TransferPlan.SAFETY_MARGIN_BYTES, state.freeBytes))
        }
        item(key = "note") { SettingsNote(stringResource(R.string.mixtape_receive_note)) }
        item(key = "actions") {
            ActionsRow {
                TextButton(onClick = onDecline, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.mixtape_receive_decline))
                }
                Button(onClick = onAccept, enabled = canAccept, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.mixtape_receive_accept))
                }
            }
        }
    }
}

@Composable
internal fun DeviceSyncMixtapeReceivedScreen(state: DeviceSyncState.MixtapeReceived, onDone: () -> Unit, onBack: () -> Unit) {
    SettingsScaffold(stringResource(R.string.settings_devicesync_title), onBack) {
        item(key = "title") {
            SettingsRow(stringResource(R.string.mixtape_done_title), icon = Icons.Rounded.CheckCircle)
        }
        item(key = "songs") {
            SettingsNote(pluralStringResource(R.plurals.mixtape_done_songs, state.songs, state.songs, state.playlistName))
        }
        if (state.failed > 0) {
            item(key = "failed") {
                SettingsNote(pluralStringResource(R.plurals.mixtape_done_failed, state.failed, state.failed))
            }
        }
        if (state.playlistSkipped) {
            item(key = "skipped") { SettingsNote(stringResource(R.string.mixtape_done_skipped)) }
        }
        if (state.songsNotInLibrary > 0) {
            item(key = "outside") {
                SettingsNote(pluralStringResource(R.plurals.devicesync_result_outside, state.songsNotInLibrary, state.songsNotInLibrary))
            }
        }
        item(key = "actions") {
            ActionsRow {
                Button(onClick = onDone, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.devicesync_done)) }
            }
        }
    }
}

/** Sender: the sleeve texts before the mixtape is offered. Control characters are dropped, lengths capped. */
@Composable
fun MixtapeSleeveDialog(defaultTitle: String, onConfirm: (MixtapeSleeve) -> Unit, onDismiss: () -> Unit) {
    var title by rememberSaveable { mutableStateOf(defaultTitle.take(MixtapeLimits.MAX_SLEEVE_TITLE)) }
    var note by rememberSaveable { mutableStateOf("") }
    var from by rememberSaveable { mutableStateOf("") }
    fun clean(s: String, max: Int, newlines: Boolean = false) =
        s.filter { it.code >= 0x20 && it.code != 0x7F || (newlines && it == '\n') }.take(max)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.mixtape_dialog_title)) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.mixtape_dialog_hint), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    title, { title = clean(it, MixtapeLimits.MAX_SLEEVE_TITLE) }, singleLine = true,
                    label = { Text(stringResource(R.string.mixtape_field_title)) }, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    note, { note = clean(it, MixtapeLimits.MAX_NOTE, newlines = true) }, minLines = 2, maxLines = 4,
                    label = { Text(stringResource(R.string.mixtape_field_note)) }, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    from, { from = clean(it, MixtapeLimits.MAX_FROM) }, singleLine = true,
                    label = { Text(stringResource(R.string.mixtape_field_from)) }, modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(MixtapeSleeve(title.trim(), note.trim(), from.trim())) }) {
                Text(stringResource(R.string.mixtape_dialog_send))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

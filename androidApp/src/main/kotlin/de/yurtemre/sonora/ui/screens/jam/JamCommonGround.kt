package de.yurtemre.sonora.ui.screens.jam

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyListScope
import de.yurtemre.sonora.R
import de.yurtemre.sonora.jam.CommonGroundUi
import de.yurtemre.sonora.ui.screens.devicesync.ActionsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsHeader

/**
 * "Songs we all have" (D-96): an opt-in switch (off in every new Jam), what it shares in one sentence, then the count,
 * a queue action and the list once two phones took part. A guest sees the section only when the host offers it.
 */
internal fun LazyListScope.commonGroundSection(
    ui: CommonGroundUi,
    isHost: Boolean,
    canQueue: Boolean,
    onToggle: (Boolean) -> Unit,
    onQueue: () -> Unit,
) {
    settingsHeader("common_ground") { stringResource(R.string.jam_common_title) }
    if (!ui.offered) {
        item(key = "common_not_offered") { SettingsNote(stringResource(R.string.jam_common_not_offered)) }
        return
    }
    item(key = "common_switch") {
        SwitchRow(
            stringResource(R.string.jam_common_switch),
            ui.enabled,
            onToggle,
            icon = Icons.Rounded.Groups,
            subtitle = stringResource(if (isHost) R.string.jam_common_switch_host else R.string.jam_common_switch_guest),
        )
    }
    if (!ui.enabled) return
    if (!ui.ready) {
        item(key = "common_waiting") {
            SettingsNote(stringResource(if (isHost) R.string.jam_common_waiting_host else R.string.jam_common_waiting_guest))
        }
        return
    }
    item(key = "common_count") {
        SettingsNote(pluralStringResource(R.plurals.jam_common_count, ui.songs.size, ui.songs.size, ui.participants))
    }
    if (ui.songs.isEmpty()) return
    if (canQueue) {
        item(key = "common_queue") {
            ActionsRow {
                Button(onClick = onQueue, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.jam_common_queue))
                }
            }
        }
    }
    ui.songs.forEach { song ->
        item(key = "common_${song.id}") {
            SettingsRow(
                song.title,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.MusicNote,
                subtitle = song.artist,
            )
        }
    }
}

package de.yurtemre.sonora.ui.screens.settings.alarm

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.alarm.AlarmSource
import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song

/** Most rows shown at once: the search field narrows a long library down. */
private const val MAX_ROWS = 100

/** Picks the song, playlist or album an alarm wakes the user with ([kind] decides which list is shown). */
@Composable
internal fun AlarmSourcePicker(
    kind: SourceKind,
    songs: List<Song>,
    playlists: List<Playlist>,
    onPick: (AlarmSource) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val needle = query.trim().lowercase()
    val title = when (kind) {
        SourceKind.Playlist -> R.string.alarm_pick_playlist
        SourceKind.Album -> R.string.alarm_pick_album
        else -> R.string.alarm_pick_song
    }
    // (primary text, secondary text, what to store)
    val rows: List<Triple<String, String, AlarmSource>> = when (kind) {
        SourceKind.Song -> remember(songs) { songs.sortedBy { it.titleLower } }
            .filter { needle.isEmpty() || it.titleLower.contains(needle) || it.artist.lowercase().contains(needle) }
            .take(MAX_ROWS)
            .map { Triple(it.title, it.artist, AlarmSource.Song(it.id)) }
        SourceKind.Playlist -> playlists
            .filter { needle.isEmpty() || it.name.lowercase().contains(needle) }
            .take(MAX_ROWS)
            .map { Triple(it.name, "", AlarmSource.Playlist(it.id)) }
        SourceKind.Album -> remember(songs) { AlbumGrouper.build(songs) }
            .filter { needle.isEmpty() || it.name.lowercase().contains(needle) || it.artist.lowercase().contains(needle) }
            .take(MAX_ROWS)
            .map { Triple(it.name, it.artist, AlarmSource.Album(it.name, it.artist)) }
        SourceKind.Default -> emptyList()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.alarm_pick_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (rows.isEmpty()) {
                    Text(
                        stringResource(R.string.alarm_pick_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp).padding(top = 8.dp)) {
                        items(rows, key = { it.third.toString() }) { (primary, secondary, source) ->
                            Column(Modifier.fillMaxWidth().clickable { onPick(source) }.padding(vertical = 10.dp)) {
                                Text(primary, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                                if (secondary.isNotBlank()) {
                                    Text(
                                        secondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

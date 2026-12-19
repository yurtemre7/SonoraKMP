package de.yurtemre.sonora.ui.screens.jam

import de.yurtemre.sonora.ui.components.displayArtist
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.jam.JamFetchState
import de.yurtemre.sonora.jam.JamQueueItem
import de.yurtemre.sonora.jam.JamUiState
import de.yurtemre.sonora.shared.jam.JamSong
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.ui.components.SongRow
import de.yurtemre.sonora.ui.components.rememberPickerSearch
import de.yurtemre.sonora.shared.library.SearchMatcher
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.screens.nowplaying.AppThemedPopup
import org.koin.compose.koinInject

/**
 * A guest's "Up next": the host's queue, read-only (no reorder or remove). Songs this phone lacks are greyed with
 * "Not on this phone" (they are skipped silently), or can be fetched temporarily from the host when the host opted
 * in ([JamUiState.Joined.allowGuestFetch]). "Add a song" shows when the host allows it.
 */
@Composable
fun JamQueueView(
    state: JamUiState.Joined,
    onAdd: (Song) -> Unit,
    modifier: Modifier = Modifier,
    onFetch: (JamSong) -> Unit = {},
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxSize()) {
        Text(
            stringResource(R.string.jam_queue_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        if (state.canAdd) {
            FilledTonalButton(onClick = { picking = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null)
                Text(stringResource(R.string.jam_add_song), Modifier.padding(start = 8.dp))
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            itemsIndexed(state.queue) { i, item ->
                JamQueueRow(
                    item = item,
                    current = i == state.index,
                    allowGuestFetch = state.allowGuestFetch,
                    onFetch = { onFetch(item.song) },
                )
            }
        }
    }
    if (picking) AppThemedPopup { JamAddSongSheet(onDismiss = { picking = false }, onPick = { picking = false; onAdd(it) }) }
}

@Composable
private fun JamQueueRow(
    item: JamQueueItem,
    current: Boolean,
    allowGuestFetch: Boolean,
    onFetch: () -> Unit,
) {
    val note = when {
        item.fetchState == JamFetchState.Fetching -> stringResource(R.string.jam_fetching_from_host)
        item.fetchState == JamFetchState.Failed && !item.available -> stringResource(R.string.jam_fetch_failed)
        !item.available -> stringResource(R.string.jam_not_on_phone)
        current -> stringResource(R.string.jam_now)
        item.fetchState == JamFetchState.Fetched -> stringResource(R.string.jam_fetched_temp)
        else -> null
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 6.dp)
            .semantics { if (note != null) stateDescription = note },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f).alpha(if (item.available || item.fetchState == JamFetchState.Fetching) 1f else 0.55f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val cs = MaterialTheme.colorScheme
            Text(
                item.song.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (current) cs.primary else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!de.yurtemre.sonora.shared.library.Placeholders.isUnknownArtist(item.song.artist)) {
                Text(
                    displayArtist(item.song.artist),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (note != null) Text(note, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        }
        if (!item.available && allowGuestFetch) {
            if (item.fetchState == JamFetchState.Fetching) {
                CircularProgressIndicator(
                    modifier = Modifier.padding(horizontal = 12.dp).size(20.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                IconButton(onClick = onFetch) {
                    Icon(
                        Icons.Rounded.Download,
                        contentDescription = stringResource(R.string.jam_fetch_from_host, item.song.title),
                    )
                }
            }
        }
    }
}

/** Pick a song from this phone's library to send to the host. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JamAddSongSheet(onDismiss: () -> Unit, onPick: (Song) -> Unit) {
    val library: LibraryRepository = koinInject()
    val songs by library.songs.collectAsStateWithLifecycle(emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    // This phone's library through the Home search's matcher, off the main thread: most relevant first, then
    // library order.
    val shown = rememberPickerSearch(songs, query) { SearchMatcher.songs(it) }.orEmpty()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Text(
                stringResource(R.string.jam_add_song),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.jam_add_search)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LazyColumn(Modifier.fillMaxWidth()) {
                items(shown, key = { it.id }) { song ->
                    SongRow(
                        title = song.displayTitle(),
                        artist = song.artist,
                        durationMs = song.durationMs,
                        onClick = { onPick(song) },
                        artwork = song.artworkPath,
                        showArtwork = true,
                    )
                }
            }
        }
    }
}

package de.yurtemre.sonora.ui.screens.jam

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.jam.JamController
import de.yurtemre.sonora.shared.jam.JamRecap
import de.yurtemre.sonora.shared.jam.JamRecapPerson
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import de.yurtemre.sonora.ui.format.currentLocale
import org.koin.compose.koinInject

/** A recap's duration split for display: under a minute, minutes, or hours and minutes. */
internal sealed interface RecapDuration {
    data object UnderMinute : RecapDuration
    data class Minutes(val minutes: Int) : RecapDuration
    data class Hours(val hours: Int, val minutes: Int) : RecapDuration
}

internal fun recapDuration(durationMs: Long): RecapDuration {
    val totalMinutes = (durationMs.coerceAtLeast(0) / 60_000L).toInt()
    return when {
        totalMinutes < 1 -> RecapDuration.UnderMinute
        totalMinutes < 60 -> RecapDuration.Minutes(totalMinutes)
        else -> RecapDuration.Hours(totalMinutes / 60, totalMinutes % 60)
    }
}

/**
 * Shows the recap of the Jam that just ended, over whatever screen is open (placed once in the app shell). The recap
 * lives in memory on this phone only; closing the sheet forgets it.
 */
@Composable
fun JamRecapHost() {
    val controller: JamController = koinInject()
    val recap by controller.recap.collectAsState()
    val scope = rememberCoroutineScope()
    val current = recap ?: return
    val playlistName = stringResource(R.string.jam_recap_playlist_name, DateFormat.getDateInstance(DateFormat.MEDIUM, currentLocale()).format(Date()))
    // A new recap (another Jam) starts with a fresh "saved" state.
    var saved by remember(current) { mutableStateOf<SaveResult?>(null) }
    JamRecapSheet(
        recap = current,
        saved = saved,
        onSave = {
            scope.launch {
                saved = try {
                    val n = controller.saveRecapAsPlaylist(playlistName)
                    if (n > 0) SaveResult.Saved(n) else SaveResult.NoneHere
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    SaveResult.Failed
                }
            }
        },
        onDismiss = controller::dismissRecap,
    )
}

internal sealed interface SaveResult {
    data class Saved(val count: Int) : SaveResult
    data object NoneHere : SaveResult
    data object Failed : SaveResult
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JamRecapSheet(recap: JamRecap, saved: SaveResult?, onSave: () -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(
            Modifier.fillMaxWidth().navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item(key = "title") {
                Text(
                    stringResource(R.string.jam_recap_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
            item(key = "summary") {
                Text(
                    stringResource(
                        R.string.jam_recap_summary,
                        durationText(recap.durationMs),
                        pluralStringResource(R.plurals.jam_recap_songs, recap.songCount, recap.songCount),
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
            item(key = "people_header") { RecapHeader(stringResource(R.string.jam_recap_people_header)) }
            itemsIndexed(recap.people, key = { i, _ -> "person_$i" }) { _, person -> PersonRow(person) }
            item(key = "songs_header") { RecapHeader(stringResource(R.string.jam_recap_songs_header)) }
            if (recap.songs.isEmpty()) {
                item(key = "no_songs") {
                    Text(
                        stringResource(R.string.jam_recap_no_songs),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
            }
            itemsIndexed(recap.songs, key = { i, _ -> "song_$i" }) { i, song ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("${i + 1}", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                    Column(Modifier.weight(1f)) {
                        Text(song.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            song.artist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            item(key = "note") {
                Text(
                    stringResource(R.string.jam_recap_local_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
            item(key = "result") {
                val text = when (saved) {
                    is SaveResult.Saved -> pluralStringResource(R.plurals.jam_recap_saved, saved.count, saved.count)
                    SaveResult.NoneHere -> stringResource(R.string.jam_recap_save_none)
                    SaveResult.Failed -> stringResource(R.string.jam_recap_save_failed)
                    null -> null
                }
                if (text != null) {
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (saved == SaveResult.Failed) cs.error else cs.primary,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
            }
            item(key = "actions") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val canSave = recap.songs.isNotEmpty() && saved !is SaveResult.Saved
                    if (canSave) {
                        Button(onClick = onSave, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null)
                            Text(stringResource(R.string.jam_recap_save), modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                    TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.jam_recap_close))
                    }
                }
            }
        }
    }
}

@Composable
private fun RecapHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun PersonRow(person: JamRecapPerson) {
    val cs = MaterialTheme.colorScheme
    val roles = listOfNotNull(
        stringResource(R.string.jam_recap_role_host).takeIf { person.isHost },
        stringResource(R.string.jam_recap_role_you).takeIf { person.isYou },
    ).joinToString(" · ")
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
        Text(
            person.name.ifBlank { stringResource(R.string.jam_recap_unnamed) },
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (roles.isNotEmpty()) {
            Text(roles, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun durationText(durationMs: Long): String = when (val d = recapDuration(durationMs)) {
    RecapDuration.UnderMinute -> stringResource(R.string.jam_recap_duration_under_minute)
    is RecapDuration.Minutes -> stringResource(R.string.jam_recap_duration_minutes, d.minutes)
    is RecapDuration.Hours -> stringResource(R.string.jam_recap_duration_hours, d.hours, d.minutes)
}

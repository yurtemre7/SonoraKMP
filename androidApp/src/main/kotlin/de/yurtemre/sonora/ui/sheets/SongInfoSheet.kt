package de.yurtemre.sonora.ui.sheets

import de.yurtemre.sonora.ui.components.displayAlbum
import de.yurtemre.sonora.ui.components.displayArtist
import android.content.ClipData
import de.yurtemre.sonora.ui.components.displayTitle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.TextButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import de.yurtemre.sonora.permissions.BluetoothDetailsRationale
import de.yurtemre.sonora.permissions.detailRows
import de.yurtemre.sonora.permissions.rememberBluetoothDetails
import de.yurtemre.sonora.playback.BluetoothOutputInfo
import de.yurtemre.sonora.playback.DecoderInfoBus
import de.yurtemre.sonora.playback.display
import org.koin.compose.koinInject
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.platform.FolderOpener
import de.yurtemre.sonora.platform.ShareHelper
import de.yurtemre.sonora.shared.model.ReplayGainSource
import de.yurtemre.sonora.playback.JamClipPolicy
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.library.cue.CuePoints
import de.yurtemre.sonora.shared.library.notes.LinerNotes
import de.yurtemre.sonora.shared.library.cue.CueRange
import de.yurtemre.sonora.shared.repo.api.CueRepository
import de.yurtemre.sonora.shared.repo.api.LinerNoteRepository
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.AlbumArt
import de.yurtemre.sonora.ui.components.ArtSize
import de.yurtemre.sonora.ui.format.DateFormats
import de.yurtemre.sonora.ui.format.DurationFormat
import de.yurtemre.sonora.ui.format.SizeFormat
import de.yurtemre.sonora.ui.format.currentLocale
import de.yurtemre.sonora.ui.theme.SleeveShape
import de.yurtemre.sonora.ui.theme.tabular
import de.yurtemre.sonora.shared.library.chapters.Chapter
import de.yurtemre.sonora.shared.library.chapters.FileChapters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

/** A label/value row; [copyable] rows copy their value on tap. */
private data class InfoRow(val label: String, val value: String, val copyable: Boolean = true)

/**
 * Song info sheet (UI-28). Metadata, file and audio groups; the audio group is shown only when it has
 * at least one row (D-17). Tapping a value copies it; the path is selectable and has its own actions.
 * Snackbars show inside the sheet so they are visible above the scrim.
 */
@Composable
fun SongInfoSheet(song: Song, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val locale = currentLocale()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)

    val copiedMsg = stringResource(R.string.sheets_info_copied)
    val folderFailed = stringResource(R.string.sheets_info_open_folder_failed)
    val shareFailed = stringResource(R.string.sheets_info_share_failed)
    fun snack(msg: String) = scope.launch {
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(msg)
    }
    fun copy(value: String) {
        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(value, value))) }
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        snack(copiedMsg)
    }

    val metadata = buildList {
        add(InfoRow(stringResource(R.string.sheets_info_title_label), song.title))
        add(InfoRow(stringResource(R.string.sheets_info_artist_label), displayArtist(song.artist)))
        add(InfoRow(stringResource(R.string.sheets_info_album_label), displayAlbum(song.album)))
        song.albumArtist?.takeIf { it.isNotBlank() }?.let { add(InfoRow(stringResource(R.string.sheets_info_album_artist_label), it)) }
        song.trackNumber?.takeIf { it > 0 }?.let { add(InfoRow(stringResource(R.string.sheets_info_track_label), it.toString())) }
        song.discNumber?.takeIf { it > 0 }?.let { add(InfoRow(stringResource(R.string.sheets_info_disc_label), it.toString())) }
        song.genre?.takeIf { it.isNotBlank() }?.let { add(InfoRow(stringResource(R.string.sheets_info_genre_label), it)) }
        song.year?.takeIf { it > 0 }?.let { add(InfoRow(stringResource(R.string.sheets_info_year_label), it.toString())) }
        add(InfoRow(stringResource(R.string.sheets_info_duration_label), DurationFormat.clockMs(song.durationMs)))
    }
    val file = buildList {
        song.fileSize?.takeIf { it > 0 }?.let { add(InfoRow(stringResource(R.string.sheets_info_size_label), SizeFormat.fileSize(context, it))) }
        song.lastModifiedMs?.let {
            add(InfoRow(stringResource(R.string.sheets_info_modified_label), DateFormats.dateTime(Instant.ofEpochMilli(it), locale)))
        }
        song.dateAddedMs?.takeIf { added -> song.lastModifiedMs == null || kotlin.math.abs(added - song.lastModifiedMs!!) > 1000 }?.let {
            add(InfoRow(stringResource(R.string.sheets_info_added_label), DateFormats.dateTime(Instant.ofEpochMilli(it), locale)))
        }
        val fmt = song.format?.takeIf { it.isNotBlank() } ?: song.filePath.substringAfterLast('.', "").takeIf { it.isNotBlank() }
        fmt?.let { add(InfoRow(stringResource(R.string.sheets_info_format_label), it.uppercase(Locale.ROOT))) }
    }
    val resources = LocalResources.current
    val decoder by koinInject<DecoderInfoBus>().state.collectAsStateWithLifecycle()
    val decoderRow = decoder?.takeIf { it.songId == song.id }?.display(
        platform = { resources.getString(R.string.sheets_info_decoder_platform, it) },
        ffmpeg = { resources.getString(R.string.sheets_info_decoder_ffmpeg, it) },
    )
    // Bluetooth output details (ROADMAP 34): only offered while the output is Bluetooth; BLUETOOTH_CONNECT is asked on tap.
    val bluetooth = rememberBluetoothDetails()
    BluetoothDetailsRationale(bluetooth)
    val btOutputs = remember(bluetooth.shown) { BluetoothOutputInfo.connected(context) }
    val rg = song.replayGain
    val audio = buildList {
        song.bitrate?.takeIf { it > 0 }?.let {
            val kbps = if (it >= 10_000) it / 1000 else it
            add(InfoRow(stringResource(R.string.sheets_info_bitrate_label), stringResource(R.string.sheets_info_bitrate_value, kbps)))
        }
        song.sampleRate?.takeIf { it > 0 }?.let {
            val khz = String.format(locale, "%.1f", it / 1000.0).removeSuffix(".0").removeSuffix(",0")
            add(InfoRow(stringResource(R.string.sheets_info_sample_rate_label), stringResource(R.string.sheets_info_sample_rate_value, khz)))
        }
        decoderRow?.let { add(InfoRow(stringResource(R.string.sheets_info_decoder_label), it)) }
        rg?.trackGain?.let { add(InfoRow(stringResource(R.string.sheets_info_rg_track_label), stringResource(R.string.sheets_info_gain_value, signed(it)))) }
        rg?.albumGain?.let { add(InfoRow(stringResource(R.string.sheets_info_rg_album_label), stringResource(R.string.sheets_info_gain_value, signed(it)))) }
        rg?.trackPeak?.let { add(InfoRow(stringResource(R.string.sheets_info_rg_track_peak_label), String.format(Locale.ROOT, "%.4f", it))) }
        rg?.albumPeak?.let { add(InfoRow(stringResource(R.string.sheets_info_rg_album_peak_label), String.format(Locale.ROOT, "%.4f", it))) }
        if (rg != null && (rg.trackGain != null || rg.albumGain != null)) {
            val source = when (rg.source) {
                ReplayGainSource.Tag -> R.string.sheets_info_rg_source_tag
                ReplayGainSource.Computed -> R.string.sheets_info_rg_source_computed
            }
            add(InfoRow(stringResource(R.string.sheets_info_rg_source_label), stringResource(source)))
        }
        // Tempo and energy come from the on-device analysis (D-108); nothing is read from or written to the file.
        val analysis = song.analysis
        if (analysis.isDone) {
            add(
                InfoRow(
                    stringResource(R.string.sheets_info_bpm_label),
                    analysis.bpm?.let { stringResource(R.string.sheets_info_bpm_value, it.roundToInt()) }
                        ?: stringResource(R.string.sheets_info_bpm_none),
                ),
            )
            analysis.energy?.let {
                add(InfoRow(stringResource(R.string.sheets_info_energy_label), stringResource(R.string.sheets_info_energy_value, (it * 100).roundToInt())))
            }
            add(InfoRow(stringResource(R.string.sheets_info_analysis_source_label), stringResource(R.string.sheets_info_analysis_source_value)))
        }
    }

    val cueRepo: CueRepository = koinInject()
    val playback: PlaybackConnection = koinInject()
    val cues by cueRepo.userCues.collectAsStateWithLifecycle(initialValue = emptyMap())
    val player by playback.player.collectAsStateWithLifecycle()
    // A State, not delegated: the 200 ms ticker must not recompose the sheet; it is only read when a button is tapped.
    val position = playback.positionMs.collectAsStateWithLifecycle(initialValue = 0L)
    val cue = cues[song.id]
    val cueInvalid = stringResource(R.string.sheets_cue_invalid)
    val cueSaved = stringResource(R.string.sheets_cue_saved)
    fun applyCue(edit: CuePoints.Edit) {
        when (edit) {
            CuePoints.Edit.Rejected -> snack(cueInvalid)
            is CuePoints.Edit.Changed -> {
                scope.launch(NonCancellable) { cueRepo.setUserCue(song.id, song.filePath, edit.range) }
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                snack(cueSaved)
            }
        }
    }
    fun clearCue(range: CueRange?) {
        scope.launch(NonCancellable) { cueRepo.setUserCue(song.id, song.filePath, range) }
    }
    // Skip-based suggestion: computed once per sheet open, off the playback path; a user cue hides it.
    var suggestion by remember(song.id) { mutableStateOf<Long?>(null) }
    LaunchedEffect(song.id, cue) {
        suggestion = if (cue != null) null else cueRepo.suggestedStart(song.id, song.filePath, song.durationMs)
    }
    val playingThis = player.currentSong?.id == song.id
    // Liner notes (D-94): private notes anchored to a time in the file.
    val notesRepo: LinerNoteRepository = koinInject()
    val notes by remember(song.id) { notesRepo.notes(song.id) }.collectAsStateWithLifecycle(initialValue = emptyList())
    var noteEdit by remember(song.id) { mutableStateOf<NoteEdit?>(null) }
    val noteSaved = stringResource(R.string.notes_saved)
    val noteDeleted = stringResource(R.string.notes_deleted)
    val noteLimit = stringResource(R.string.notes_limit, LinerNotes.MAX_PER_SONG)
    fun currentFileMs() = CuePoints.fileMs(player.clipStartMs, position.value)
    // Embedded chapters (ID3 CHAP, MP4 chpl), read once per sheet open off the main thread. Virtual CUE tracks have none.
    var chapters by remember(song.id) { mutableStateOf<List<Chapter>>(emptyList()) }
    LaunchedEffect(song.id, song.filePath) {
        chapters = if (song.id < 0) emptyList() else withContext(Dispatchers.IO) { FileChapters.read(song.filePath, song.durationMs) }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Box {
            LazyColumn(Modifier.fillMaxWidth().testTag("song_info_sheet")) {
                item(key = "header") { Header(song) }
                item(key = "g_meta") { GroupTitle(stringResource(R.string.sheets_info_group_metadata)) }
                metadata.forEach { row -> item(key = "m_${row.label}") { ValueRow(row) { copy(row.value) } } }
                item(key = "g_file") { GroupTitle(stringResource(R.string.sheets_info_group_file)) }
                item(key = "path") {
                    PathBlock(
                        path = song.filePath,
                        onOpenFolder = {
                            if (FolderOpener.open(context, song.filePath) == FolderOpener.Result.FAILED) snack(folderFailed)
                        },
                        onCopy = { copy(song.filePath) },
                        onShare = {
                            if (!ShareHelper.share(context, listOf(ShareHelper.Item(song.filePath, song.id.takeIf { it > 0 })))) {
                                snack(shareFailed)
                            }
                        },
                    )
                }
                file.forEach { row -> item(key = "f_${row.label}") { ValueRow(row) { copy(row.value) } } }
                if (audio.isNotEmpty()) {
                    item(key = "g_audio") { GroupTitle(stringResource(R.string.sheets_info_group_audio)) }
                    audio.forEach { row -> item(key = "a_${row.label}") { ValueRow(row) { copy(row.value) } } }
                }
                if (btOutputs.isNotEmpty()) {
                    item(key = "g_bt") { GroupTitle(stringResource(R.string.bt_details_group)) }
                    if (!bluetooth.shown) {
                        item(key = "bt_show") {
                            TextButton(
                                onClick = { bluetooth.request() },
                                modifier = Modifier.padding(horizontal = 12.dp).heightIn(min = 48.dp),
                            ) { Text(stringResource(R.string.bt_details_show)) }
                        }
                    } else {
                        btOutputs.firstOrNull()?.detailRows(resources, locale)?.forEach { row ->
                            item(key = "bt_${row.first}") { ValueRow(InfoRow(row.first, row.second, copyable = false)) {} }
                        }
                        item(key = "bt_note") {
                            Text(
                                stringResource(R.string.bt_details_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
                if (chapters.isNotEmpty()) {
                    item(key = "g_chapters") { GroupTitle(stringResource(R.string.sheets_chapters_group)) }
                    if (!playingThis) {
                        item(key = "chapters_hint") {
                            Text(
                                stringResource(R.string.sheets_chapters_hint_play),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                            )
                        }
                    }
                    chapters.forEachIndexed { i, chapter ->
                        item(key = "ch_$i") {
                            ChapterRow(chapter, enabled = playingThis) {
                                playback.seekTo((chapter.startMs - player.clipStartMs.coerceAtLeast(0L)).coerceAtLeast(0L))
                            }
                        }
                    }
                }
                // CUE virtual tracks (negative id) are slices of a file already; the cue editor is for whole files.
                if (song.id >= 0) {
                    item(key = "g_cue") { GroupTitle(stringResource(R.string.sheets_cue_group)) }
                    suggestion?.let { start ->
                        item(key = "cue_suggestion") {
                            SuggestionRow(
                                text = stringResource(R.string.sheets_cue_suggested, DurationFormat.clockMs(start)),
                                onAccept = {
                                    suggestion = null
                                    scope.launch(NonCancellable) { cueRepo.acceptSuggestion(song.id, song.filePath) }
                                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                    snack(cueSaved)
                                },
                                onDismiss = {
                                    suggestion = null
                                    scope.launch(NonCancellable) { cueRepo.dismissSuggestion(song.id, song.filePath) }
                                },
                            )
                        }
                    }
                    item(key = "cue_start") {
                        CueRow(
                            label = stringResource(R.string.sheets_cue_start_label),
                            value = cue?.startMs?.takeIf { it > 0 }?.let(::cueTime),
                            canSet = playingThis,
                            onSet = { applyCue(CuePoints.withStart(cue, currentFileMs(), song.durationMs)) },
                            onClear = { clearCue(CuePoints.clearStart(cue)) },
                        )
                    }
                    item(key = "cue_end") {
                        CueRow(
                            label = stringResource(R.string.sheets_cue_end_label),
                            value = cue?.endMs?.let(::cueTime),
                            canSet = playingThis,
                            onSet = { applyCue(CuePoints.withEnd(cue, currentFileMs(), song.durationMs)) },
                            onClear = { clearCue(CuePoints.clearEnd(cue)) },
                        )
                    }
                    item(key = "cue_hint") {
                        val hint = when {
                            JamClipPolicy.jamActive -> R.string.sheets_cue_hint_jam
                            !playingThis -> R.string.sheets_cue_hint_play
                            else -> R.string.sheets_cue_applies
                        }
                        Text(
                            stringResource(hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                        )
                    }
                }
                // Virtual CUE tracks (negative id) have no stable file position of their own: no notes there.
                if (song.id >= 0) {
                    item(key = "g_notes") { GroupTitle(stringResource(R.string.notes_group)) }
                    item(key = "notes_actions") {
                        LinerNoteActions(
                            canAddHere = playingThis,
                            onAddHere = { noteEdit = NoteEdit.New(currentFileMs()) },
                            onAddAt = { noteEdit = NoteEdit.New(null) },
                        )
                    }
                    notes.forEach { n -> item(key = "note_${n.id}") { LinerNoteRow(n) { noteEdit = NoteEdit.Existing(n) } } }
                    item(key = "notes_hint") {
                        Text(
                            stringResource(if (notes.isEmpty()) R.string.notes_hint_empty else R.string.notes_hint_private),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                        )
                    }
                }
                item(key = "bottom") { Spacer(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
            noteEdit?.let { edit ->
                LinerNoteDialog(
                    edit = edit,
                    onSave = { positionMs, text ->
                        noteEdit = null
                        scope.launch(NonCancellable) {
                            val ok = when (edit) {
                                is NoteEdit.New ->
                                    notesRepo.add(song.id, song.filePath, positionMs, text, song.durationMs, System.currentTimeMillis()) != null
                                is NoteEdit.Existing -> notesRepo.update(edit.note.id, positionMs, text, song.durationMs)
                            }
                            snack(if (ok) noteSaved else noteLimit)
                        }
                    },
                    onDelete = (edit as? NoteEdit.Existing)?.let { e ->
                        {
                            noteEdit = null
                            scope.launch(NonCancellable) { notesRepo.delete(e.note.id) }
                            snack(noteDeleted)
                        }
                    },
                    onDismiss = { noteEdit = null },
                )
            }
        }
    }
}

/** `m:ss.t`, the cue precision shown to the user (tenths of a second). */
private fun cueTime(ms: Long): String = DurationFormat.clockMs(ms) + "." + (ms.coerceAtLeast(0) % 1000 / 100)

/** "Suggested start: m:ss" with Accept (becomes the user's cue) and Dismiss (never suggested again). */
@Composable
private fun SuggestionRow(text: String, onAccept: () -> Unit, onDismiss: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge.tabular(),
            modifier = Modifier.heightIn(min = 40.dp).padding(top = 8.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(
                onClick = onAccept,
                modifier = Modifier.heightIn(min = 48.dp),
                shapes = ButtonDefaults.shapes(),
                contentPadding = ButtonDefaults.SmallContentPadding,
            ) { Text(stringResource(R.string.sheets_cue_accept)) }
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.sheets_cue_dismiss))
            }
        }
    }
}

/** One cue (start or end): its value, "use current position" (only while this song plays) and clear. */
@Composable
private fun CueRow(label: String, value: String?, canSet: Boolean, onSet: () -> Unit, onClear: () -> Unit) {
    val setAction = stringResource(R.string.sheets_cue_set_action, label)
    val clearAction = stringResource(R.string.sheets_cue_clear_action, label)
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.4f),
            )
            Text(
                value ?: stringResource(R.string.sheets_cue_unset),
                style = MaterialTheme.typography.bodyLarge.tabular(),
                modifier = Modifier.weight(0.6f),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(
                onClick = onSet,
                enabled = canSet,
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = setAction },
                shapes = ButtonDefaults.shapes(),
                contentPadding = ButtonDefaults.SmallContentPadding,
            ) { Text(stringResource(R.string.sheets_cue_set_here), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            TextButton(
                onClick = onClear,
                enabled = value != null,
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = clearAction },
            ) { Text(stringResource(R.string.sheets_cue_clear)) }
        }
    }
}

/** One embedded chapter: start time and title; tapping seeks (only enabled while this song plays). */
@Composable
private fun ChapterRow(chapter: Chapter, enabled: Boolean, onSeek: () -> Unit) {
    val time = DurationFormat.clockMs(chapter.startMs)
    val action = stringResource(R.string.sheets_chapters_seek_action, chapter.title)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, onClickLabel = action, onClick = onSeek)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(time, style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(chapter.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private fun signed(v: Double): String = (if (v >= 0) "+" else "") + String.format(Locale.ROOT, "%.2f", v)

@Composable
private fun Header(song: Song) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AlbumArt(song.artworkPath, song.album, Modifier.size(72.dp), size = ArtSize.Small, shape = SleeveShape, artist = song.artist)
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.sheets_info_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(song.displayTitle(), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun GroupTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 4.dp).semantics { heading() },
    )
}

@Composable
private fun ValueRow(row: InfoRow, onCopy: () -> Unit) {
    val copyLabel = stringResource(R.string.sheets_info_copy_action, row.label)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = row.copyable, onClickLabel = copyLabel, onClick = onCopy)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            row.label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.4f),
        )
        Text(
            row.value,
            style = MaterialTheme.typography.bodyLarge.tabular(),
            modifier = Modifier.weight(0.6f),
        )
    }
}

@Composable
private fun PathBlock(path: String, onOpenFolder: () -> Unit, onCopy: () -> Unit, onShare: () -> Unit) {
    val copyLabel = stringResource(R.string.sheets_info_copy_path)
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        Text(
            stringResource(R.string.sheets_info_path_label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SelectionContainer(
            Modifier.semantics { customActions = listOf(CustomAccessibilityAction(copyLabel) { onCopy(); true }) },
        ) {
            Text(path, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp).testTag("song_info_path"))
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            PathAction(Icons.Rounded.FolderOpen, R.string.sheets_info_open_folder, onOpenFolder, Modifier.weight(1f))
            PathAction(Icons.Rounded.ContentCopy, R.string.sheets_info_copy_path, onCopy, Modifier.weight(1f))
            PathAction(Icons.Rounded.Share, R.string.sheets_info_share, onShare, Modifier.weight(1f))
        }
    }
}

@Composable
private fun PathAction(icon: ImageVector, label: Int, onClick: () -> Unit, modifier: Modifier) {
    val text = stringResource(label)
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        shapes = ButtonDefaults.shapes(),
        contentPadding = ButtonDefaults.SmallContentPadding,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

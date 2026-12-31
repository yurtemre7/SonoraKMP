package de.yurtemre.sonora.ui.sheets

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.whileFileReleased
import de.yurtemre.sonora.permissions.TagAccessDialogs
import de.yurtemre.sonora.permissions.rememberAskedUpFront
import de.yurtemre.sonora.permissions.rememberTagAccessFixer
import de.yurtemre.sonora.shared.fileops.AccessChannel
import de.yurtemre.sonora.shared.fileops.AccessDecision
import de.yurtemre.sonora.shared.fileops.TagProblem
import de.yurtemre.sonora.platform.TagFileAccess
import de.yurtemre.sonora.shared.library.TagEdit
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.ui.components.ActionButtons
import de.yurtemre.sonora.ui.components.DialogAction
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/**
 * Tag editor: title, artist, album, album artist, genre, year, track, disc and lyrics. Saving writes into the audio
 * file in place and then updates the library row (D-121). With All files access (the main route) nothing is asked on
 * save; without it the editor asks for it up front, and a save it can't do yet asks for what is missing (All files
 * access, a folder, a restart, or as a fallback the system's per-file prompt) and then continues by itself.
 */
@Composable
fun TagEditorSheet(song: Song, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val library: LibraryRepository = koinInject()
    val playback: PlaybackConnection = koinInject()
    val scope = rememberCoroutineScope()

    // The form, what the file held and the picked cover are kept across a rotation; the rest is read again.
    var edit by retain { mutableStateOf(TagEdit.from(song)) }
    // The form as read from the file itself: only fields that differ from it get written.
    var baseline by retain { mutableStateOf<TagEdit?>(null) }
    var loaded by remember { mutableStateOf<TagFileAccess.Loaded?>(null) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    // What went wrong last (reading, a grant or writing), shown with its specific message.
    var problem by remember { mutableStateOf<TagProblem?>(null) }
    var message by remember { mutableStateOf<Int?>(null) }
    var showErrors by remember { mutableStateOf(false) }
    // Front cover picked from the Cover Art Archive; embedded together with the tags on save.
    var pendingCover by retain { mutableStateOf<ByteArray?>(null) }

    // Every grant (All files access, a folder, a prompt) re-resolves the file here; a save waiting for one continues.
    var loadAttempt by remember { mutableIntStateOf(0) }
    var pendingSave by remember { mutableStateOf(false) }
    var askedUpFront by rememberAskedUpFront()
    val fixer = rememberTagAccessFixer(
        onChanged = { loadAttempt++ },
        onMediaGranted = { pendingSave = true; loadAttempt++ },
        onMediaDenied = { saving = false; pendingSave = false; message = R.string.tag_edit_permission_denied },
        onMediaError = { saving = false; pendingSave = false; message = R.string.batch_tag_grant_error },
    )
    TagAccessDialogs(fixer, onDeclined = { pendingSave = false; saving = false })

    fun doWrite() {
        val base = baseline ?: return
        saving = true
        val submitted = edit
        val submittedCover = pendingCover
        scope.launch {
            // File write, scan wait and Room update commit together: a recreated activity must not cancel the save
            // between the file and the library.
            val result: Pair<SaveResult, TagProblem?> = withContext(NonCancellable) {
                // The song may be playing: it is released from the player for the in-place write and re-prepared after.
                val failure = playback.whileFileReleased(song.id) { TagFileAccess.write(context, song, submitted.normalized(), base, submittedCover) }
                if (failure != null) return@withContext SaveResult.FileFailed to failure
                // The file now holds `submitted`: retries must diff against it, not the stale load.
                baseline = submitted.normalized()
                pendingCover = null
                try { library.updateTags(song.id, submitted) } catch (_: Throwable) { return@withContext SaveResult.LibraryFailed to null }
                // Closes here, not below: an editor reopened by a rotation during the save has to close too.
                onDismiss()
                SaveResult.Saved to null
            }
            currentCoroutineContext().ensureActive() // the save above ran to completion; skip UI callbacks if we were cancelled
            when (result.first) {
                SaveResult.Saved -> onSaved()
                SaveResult.LibraryFailed -> { saving = false; message = R.string.batch_tag_report_library_failed }
                SaveResult.FileFailed -> {
                    saving = false
                    problem = result.second
                    // A grant went missing since the file was read: re-resolve so the right button shows.
                    if (result.second?.kind == TagProblem.Kind.NoAccess || result.second?.kind == TagProblem.Kind.RestartToApply) loadAttempt++
                }
            }
        }
    }

    /** Writes now, or asks for what the write needs first (the save continues once it is given). */
    fun proceed(l: TagFileAccess.Loaded) {
        val w = l.write
        when {
            w is AccessDecision.Ready -> doWrite()
            w is AccessDecision.NeedsGrant && w.fallback == AccessChannel.MediaStore && l.mediaUri != null -> {
                saving = true
                fixer.requestMediaWrite(listOfNotNull(l.mediaUri))
            }
            w is AccessDecision.NeedsGrant -> { saving = false; pendingSave = true; fixer.fixFor(l) }
            w is AccessDecision.Blocked -> { saving = false; problem = w.problem }
            else -> saving = false
        }
    }

    LaunchedEffect(song.id, loadAttempt) {
        loading = true
        val l = TagFileAccess.open(context, song)
        loaded = l
        problem = l.problem
        if (l.problem == null) message = null
        val tags = l.tags
        if (tags != null) {
            // A reload after a grant keeps what was typed; only the first read fills the form.
            if (baseline == null) edit = tags
            baseline = tags
        }
        loading = false
        if (!askedUpFront && Build.VERSION.SDK_INT >= 30 && !fixer.fileAccessGranted && !pendingSave) {
            askedUpFront = true
            fixer.askUpFront()
        }
        if (pendingSave) {
            pendingSave = false
            if (tags != null && l.problem == null) proceed(l) else saving = false
        }
    }

    fun save() {
        showErrors = true
        if (edit.error() != null) return
        val l = loaded ?: return
        message = null
        problem = null
        proceed(l)
    }

    // Before the file is read the form can't be edited, so there is nothing to lose.
    val dirty = pendingCover != null || baseline?.let { it.normalized() != edit.normalized() } == true
    EditorBottomSheet(dirty = dirty, busy = saving, onDismiss = onDismiss) { leave ->
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
                .testTag("tag_editor_sheet"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.tag_edit_title), style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
            val current = loaded
            val enabled = !loading && !saving && current?.tags != null
            val err = if (showErrors) edit.error() else null
            Field(R.string.sheets_info_title_label, edit.title, enabled, err == TagEdit.Error.EmptyTitle, R.string.tag_edit_error_title) { edit = edit.copy(title = it) }
            Field(R.string.sheets_info_artist_label, edit.artist, enabled) { edit = edit.copy(artist = it) }
            Field(R.string.sheets_info_album_label, edit.album, enabled) { edit = edit.copy(album = it) }
            Field(R.string.sheets_info_album_artist_label, edit.albumArtist, enabled) { edit = edit.copy(albumArtist = it) }
            Field(R.string.sheets_info_genre_label, edit.genre, enabled) { edit = edit.copy(genre = it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(R.string.sheets_info_year_label, edit.year, enabled, err == TagEdit.Error.BadYear, R.string.tag_edit_error_number, number = true, modifier = Modifier.weight(1f)) { edit = edit.copy(year = it) }
                Field(R.string.sheets_info_track_label, edit.track, enabled, err == TagEdit.Error.BadTrack, R.string.tag_edit_error_number, number = true, modifier = Modifier.weight(1f)) { edit = edit.copy(track = it) }
                Field(R.string.sheets_info_disc_label, edit.disc, enabled, err == TagEdit.Error.BadDisc, R.string.tag_edit_error_number, number = true, modifier = Modifier.weight(1f)) { edit = edit.copy(disc = it) }
            }
            Field(R.string.tag_edit_lyrics, edit.lyrics, enabled, singleLine = false) { edit = edit.copy(lyrics = it) }
            TagLookupSection(
                song = song,
                edit = edit,
                enabled = enabled,
                coverChosen = pendingCover != null,
                onApply = { c ->
                    // Prefill only; nothing is written until Save. Track/disc only when MusicBrainz knows them.
                    edit = edit.copy(
                        title = c.title,
                        artist = c.artist.ifBlank { edit.artist },
                        album = c.album.ifBlank { edit.album },
                        year = c.year?.toString() ?: edit.year,
                        track = c.track?.toString() ?: edit.track,
                        disc = c.disc?.toString() ?: edit.disc,
                    )
                },
                onCoverChosen = { pendingCover = it },
                onNavigateAway = { open -> leave { onDismiss(); open() } },
            )
            val errorColor = androidx.compose.material3.MaterialTheme.colorScheme.error
            message?.let { Text(stringResource(it), color = errorColor) }
            problem?.let { Text(tagProblemMessage(it, current?.grant), color = errorColor, modifier = Modifier.testTag("tag_edit_problem")) }
            val grant = current?.grant
            if (current != null && grant != null && !loading) {
                // Editable through the per-file prompt only: say so, and offer All files access to skip it.
                if (current.editable && problem == null) {
                    Text(stringResource(R.string.tag_problem_media_fallback), style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { fixer.fixFor(current) }, enabled = !saving, modifier = Modifier.testTag("tag_edit_allow_access")) {
                    Text(grantLabel(grant))
                }
            }
            ActionButtons(
                confirm = DialogAction(
                    stringResource(if (saving) R.string.tag_edit_saving else R.string.tag_edit_save),
                    enabled = enabled, modifier = Modifier.testTag("tag_editor_save"), onClick = ::save,
                ),
                dismiss = DialogAction(stringResource(R.string.tag_edit_cancel), enabled = !saving) { leave(onDismiss) },
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp).navigationBarsPadding(),
            )
        }
    }
}

private enum class SaveResult { Saved, FileFailed, LibraryFailed }

@Composable
private fun Field(
    label: Int,
    value: String,
    enabled: Boolean,
    isError: Boolean = false,
    errorText: Int? = null,
    number: Boolean = false,
    singleLine: Boolean = true,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        enabled = enabled,
        isError = isError,
        supportingText = if (isError && errorText != null) ({ Text(stringResource(errorText)) }) else null,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 4,
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        modifier = modifier,
    )
}

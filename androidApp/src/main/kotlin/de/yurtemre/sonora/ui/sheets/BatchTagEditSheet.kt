package de.yurtemre.sonora.ui.sheets

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.files.FileService
import de.yurtemre.sonora.permissions.TagAccessDialogs
import de.yurtemre.sonora.permissions.rememberAskedUpFront
import de.yurtemre.sonora.permissions.rememberTagAccessFixer
import de.yurtemre.sonora.platform.BatchTagWriter
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.fileops.AccessGrant
import de.yurtemre.sonora.platform.TagFileAccess
import de.yurtemre.sonora.shared.fileops.FolderCoverResult
import de.yurtemre.sonora.shared.library.BatchField
import de.yurtemre.sonora.shared.library.BatchPlan
import de.yurtemre.sonora.shared.library.BatchReport
import de.yurtemre.sonora.shared.library.BatchTagEdit
import de.yurtemre.sonora.shared.library.BatchTagFields
import de.yurtemre.sonora.shared.library.BatchTarget
import de.yurtemre.sonora.shared.library.CoverImage
import de.yurtemre.sonora.shared.library.FileOutcome
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.io.ByteArrayOutputStream

private enum class Phase { Form, Reading, Preview, Writing, Report }

private const val MAX_PREVIEW_SONGS = 30
private const val MAX_REPORT_OK_ROWS = 50

/**
 * Batch tag editor (roadmap 39): artist, album artist, album, genre, year and disc number for [songs], plus an
 * optional front cover from a local image. Flow: form (blank keeps each song's value) -> preview of exactly what
 * would change -> explicit confirmation -> per-file report. Nothing is written before the confirm button. Each file
 * goes through the same copy / edit / write-back path as the single-song editor ([TagFileAccess.write]), with the
 * same system write prompt (one prompt for the whole batch on API 30+).
 *
 * [prefill] (from the album lookup, D-109) starts the same flow with fields, per-song titles, an embedded cover and
 * an optional `folder.jpg` already filled in: it goes straight to the preview, and nothing is written (files or
 * `folder.jpg`) before the confirm button there.
 *
 * [onWritten] gets the report once a confirmed write finished (the batch album lookup marks a row applied with it).
 *
 * File access follows D-121: All files access is asked up front (API 30+) and is then the only route, with no
 * prompt. Songs that still need a grant are counted in the preview with a button for it; granting re-reads them and
 * returns to the same preview, so nothing is retyped. Without All files access the system's per-file prompt is the
 * fallback. Songs that can't be edited are left out with the reason (format, missing, unreadable, CUE, repair).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchTagEditSheet(
    songs: List<Song>,
    onDismiss: () -> Unit,
    prefill: AlbumLookupApply? = null,
    onWritten: ((BatchReport, folderSaved: Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val library: LibraryRepository = koinInject()
    val files: FileService = koinInject()
    val playback: PlaybackConnection = koinInject()
    val scope = rememberCoroutineScope()
    val byId = remember(songs) { songs.associateBy { it.id } }

    val titles = remember(prefill) { prefill?.titles.orEmpty() }
    val folder = prefill?.folder
    var phase by remember { mutableStateOf(if (prefill != null) Phase.Reading else Phase.Form) }
    // Reading and writing can't be swiped or backed away (a write runs to its report).
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || (phase != Phase.Reading && phase != Phase.Writing) },
    )
    var fields by remember { mutableStateOf(prefill?.fields ?: BatchTagFields()) }
    var cover by remember { mutableStateOf(prefill?.embedCover) }
    var folderResult by remember { mutableStateOf<FolderCoverResult?>(null) }
    var coverProblem by remember { mutableStateOf<Int?>(null) }
    var showErrors by remember { mutableStateOf(false) }
    var formMessage by remember { mutableStateOf<Int?>(null) }
    var plan by remember { mutableStateOf<BatchPlan?>(null) }
    var skipped by remember { mutableStateOf<List<TagFileAccess.Loaded>>(emptyList()) }
    // Songs that become editable once a grant is given (part of [skipped] until then), and the one to ask for.
    var needAccess by remember { mutableIntStateOf(0) }
    var grantFor by remember { mutableStateOf<TagFileAccess.Loaded?>(null) }
    // Files writable only through the system's per-file prompt (no All files access): asked for on confirm.
    var promptUris by remember { mutableStateOf<Map<Long, Uri>>(emptyMap()) }
    var report by remember { mutableStateOf<BatchReport?>(null) }
    var done by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var denied by remember { mutableStateOf(false) }
    var grantError by remember { mutableStateOf(false) }
    // API 24 to 29: file access is asked once before the first write of a batch, so no per-file prompt loop follows.
    var askedLegacyAccess by remember { mutableStateOf(false) }
    var confirmAfterGrant by remember { mutableStateOf(false) }

    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { picked ->
        if (picked != null) scope.launch {
            val bytes = withContext(Dispatchers.IO) { readBounded(context, picked, CoverImage.MAX_BYTES) }
            val problem = bytes?.let { CoverImage.problem(it) }
            when {
                bytes == null -> { cover = null; coverProblem = R.string.batch_tag_cover_error_read }
                problem == CoverImage.Problem.TooLarge -> { cover = null; coverProblem = R.string.batch_tag_cover_error_large }
                problem != null -> { cover = null; coverProblem = R.string.batch_tag_cover_error_format }
                else -> { cover = bytes; coverProblem = null }
            }
        }
    }

    fun startWrite() {
        val p = plan ?: return
        val coverBytes = cover
        val work = p.toWrite
        done = 0
        total = work.size
        phase = Phase.Writing
        scope.launch {
            // Files, scan waits and library rows commit together: a recreated activity must not cancel the batch
            // between a file and its row.
            val entries = withContext(NonCancellable) {
                val out = BatchTagWriter.write(context, library, p, byId, skipped, coverBytes, playback) { done = it }
                if (folder != null) folderResult = files.saveFolderCover(folder.dir, folder.jpeg, folder.replaceExisting)
                out
            }
            val r = BatchReport(entries)
            report = r
            phase = Phase.Report
            onWritten?.invoke(r, folderResult is FolderCoverResult.Saved)
        }
    }

    var reviewAgain by remember { mutableIntStateOf(0) }
    // Set when a confirm waited for the legacy dialog: the re-read preview then writes without another tap.
    var confirmAfterReview by remember { mutableStateOf(false) }
    var askedUpFront by rememberAskedUpFront()
    // One fixer for every grant: All files access, a folder, the legacy dialog, and the per-file prompts (fallback).
    val fixer = rememberTagAccessFixer(
        onChanged = {
            when {
                confirmAfterGrant -> { confirmAfterGrant = false; confirmAfterReview = true; reviewAgain++ }
                phase == Phase.Preview -> reviewAgain++
            }
        },
        onMediaGranted = ::startWrite,
        onMediaDenied = { denied = true; phase = Phase.Preview },
        onMediaError = { grantError = true; phase = Phase.Preview },
    )
    TagAccessDialogs(fixer, onDeclined = { confirmAfterGrant = false })

    fun confirmWrite() {
        denied = false
        grantError = false
        val p = plan ?: return
        val prompts = p.toWrite.mapNotNull { promptUris[it.songId] }
        if (prompts.isEmpty()) startWrite() else fixer.requestMediaWrite(prompts)
    }

    fun review() {
        showErrors = true
        if (fields.error() != null) return
        if (fields.isEmpty() && cover == null && titles.isEmpty() && folder == null) { formMessage = R.string.batch_tag_nothing; return }
        formMessage = null
        phase = Phase.Reading
        scope.launch {
            val loaded = TagFileAccess.load(context, songs)
            val ok = loaded.filter { it.editable }
            skipped = loaded.filter { !it.editable }
            needAccess = loaded.count { it.needsAccess }
            grantFor = batchGrant(loaded)
            promptUris = ok.mapNotNull { l -> l.mediaUri?.let { l.song.id to it } }.toMap()
            plan = BatchTagEdit.plan(
                fields, ok.map { BatchTarget(it.song.id, it.song.title, it.tags!!) }, withCover = cover != null, titles = titles,
                // An album lookup's case- or accent-only differences are already fine (D-118); a typed form value is not.
                keepEquivalent = prefill != null,
            )
            phase = Phase.Preview
            if (confirmAfterReview) {
                confirmAfterReview = false
                if (plan?.toWrite?.isNotEmpty() == true || folder != null) confirmWrite()
            }
        }
    }

    // A grant re-reads the songs (the channel may have changed) and lands on the same preview; the form stays.
    LaunchedEffect(reviewAgain) { if (reviewAgain > 0 && (phase == Phase.Preview || phase == Phase.Reading)) review() }

    fun confirm() {
        // API 24 to 29: file access is asked once before the first write, so no per-file prompt loop follows.
        if (Build.VERSION.SDK_INT < 30 && !fixer.fileAccessGranted && !askedLegacyAccess) {
            askedLegacyAccess = true
            confirmAfterGrant = true
            fixer.fix(AccessGrant.LegacyWrite)
            return
        }
        confirmWrite()
    }

    LaunchedEffect(Unit) {
        // D-121: All files access is the main route; ask for it once when the sheet opens (API 30+).
        if (!askedUpFront && Build.VERSION.SDK_INT >= 30 && !fixer.fileAccessGranted) {
            askedUpFront = true
            fixer.askUpFront()
        }
        if (prefill != null) review()
    }

    val busy = phase == Phase.Reading || phase == Phase.Writing
    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
                .testTag("batch_tag_sheet"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (phase) {
                Phase.Form, Phase.Reading -> {
                    val enabled = phase == Phase.Form
                    Text(pluralStringResource(R.plurals.batch_tag_title, songs.size, songs.size), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.batch_tag_hint), style = MaterialTheme.typography.bodyMedium)
                    val err = if (showErrors) fields.error() else null
                    BatchTextField(R.string.sheets_info_artist_label, fields.artist, enabled) { fields = fields.copy(artist = it) }
                    BatchTextField(R.string.sheets_info_album_artist_label, fields.albumArtist, enabled) { fields = fields.copy(albumArtist = it) }
                    BatchTextField(R.string.sheets_info_album_label, fields.album, enabled) { fields = fields.copy(album = it) }
                    BatchTextField(R.string.sheets_info_genre_label, fields.genre, enabled) { fields = fields.copy(genre = it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BatchTextField(R.string.sheets_info_year_label, fields.year, enabled, err == BatchTagFields.Error.BadYear, number = true, modifier = Modifier.weight(1f)) { fields = fields.copy(year = it) }
                        BatchTextField(R.string.sheets_info_disc_label, fields.disc, enabled, err == BatchTagFields.Error.BadDisc, number = true, modifier = Modifier.weight(1f)) { fields = fields.copy(disc = it) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { coverPicker.launch("image/*") }, enabled = enabled, modifier = Modifier.testTag("batch_tag_pick_cover")) {
                            Text(stringResource(if (cover == null) R.string.batch_tag_cover_pick else R.string.batch_tag_cover_change))
                        }
                        if (cover != null) TextButton(onClick = { cover = null }, enabled = enabled) { Text(stringResource(R.string.batch_tag_cover_remove)) }
                    }
                    cover?.let { Text(stringResource(R.string.batch_tag_cover_chosen, formatSize(it.size)), style = MaterialTheme.typography.bodySmall) }
                    coverProblem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                    formMessage?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp).navigationBarsPadding(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onDismiss, enabled = enabled) { Text(stringResource(R.string.tag_edit_cancel)) }
                        Button(onClick = ::review, enabled = enabled, modifier = Modifier.testTag("batch_tag_review")) {
                            Text(stringResource(if (enabled) R.string.batch_tag_review else R.string.batch_tag_reading))
                        }
                    }
                }
                Phase.Preview -> {
                    val p = plan ?: return@Column
                    val action = BatchTagEdit.previewAction(p.toWrite.size, folder != null, needAccess)
                    PreviewBody(p, skipped, folder)
                    if (promptUris.isNotEmpty()) {
                        Text(pluralStringResource(R.plurals.batch_tag_media_prompt, promptUris.size, promptUris.size), style = MaterialTheme.typography.bodySmall)
                    }
                    if (action == BatchTagEdit.PreviewAction.Nothing) {
                        Text(
                            stringResource(if (skipped.isEmpty()) R.string.batch_tag_nothing_to_change else R.string.batch_tag_nothing_writable),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (denied) Text(stringResource(R.string.tag_edit_permission_denied), color = MaterialTheme.colorScheme.error)
                    if (grantError) Text(stringResource(R.string.batch_tag_grant_error), color = MaterialTheme.colorScheme.error)
                    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp).navigationBarsPadding(), horizontalArrangement = Arrangement.End) {
                        // A lookup prefill has no form to go back to: Back would show empty fields.
                        if (prefill == null) TextButton(onClick = { phase = Phase.Form }) { Text(stringResource(R.string.batch_tag_back)) }
                        when (action) {
                            BatchTagEdit.PreviewAction.AskAccess -> {
                                if (p.toWrite.isNotEmpty() || folder != null) {
                                    TextButton(onClick = ::confirm, modifier = Modifier.testTag("batch_tag_confirm")) {
                                        Text(confirmLabel(p.toWrite.size))
                                    }
                                }
                                val g = grantFor
                                Button(onClick = { g?.let { fixer.fixFor(it) } }, enabled = g != null, modifier = Modifier.testTag("batch_tag_allow_access")) {
                                    Text(g?.grant?.let { grantLabel(it) } ?: stringResource(R.string.album_lookup_folder_allow))
                                }
                            }
                            BatchTagEdit.PreviewAction.Write -> Button(onClick = ::confirm, modifier = Modifier.testTag("batch_tag_confirm")) {
                                Text(confirmLabel(p.toWrite.size))
                            }
                            BatchTagEdit.PreviewAction.Nothing -> Button(onClick = onDismiss, modifier = Modifier.testTag("batch_tag_close")) {
                                Text(stringResource(R.string.batch_tag_close))
                            }
                        }
                    }
                }
                Phase.Writing -> {
                    Text(stringResource(R.string.batch_tag_title_writing), style = MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 24.dp)) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.batch_tag_writing, done, total))
                    }
                }
                Phase.Report -> {
                    val r = report ?: return@Column
                    ReportBody(r, plan?.unchanged ?: 0, folderResult, folder)
                    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp).navigationBarsPadding(), horizontalArrangement = Arrangement.End) {
                        Button(onClick = onDismiss, modifier = Modifier.testTag("batch_tag_close")) { Text(stringResource(R.string.batch_tag_close)) }
                    }
                }
            }
        }
    }
}

/** "Write to N files", or "Save folder.jpg" when only the `folder.jpg` is left to write. */
@Composable
private fun confirmLabel(files: Int): String =
    if (files == 0) stringResource(R.string.album_lookup_confirm_folder_only)
    else pluralStringResource(R.plurals.batch_tag_confirm, files, files)

@Composable
private fun PreviewBody(plan: BatchPlan, skipped: List<TagFileAccess.Loaded>, folder: FolderCoverRequest?) {
    val labels = mapOf(
        BatchField.Artist to stringResource(R.string.sheets_info_artist_label),
        BatchField.AlbumArtist to stringResource(R.string.sheets_info_album_artist_label),
        BatchField.Album to stringResource(R.string.sheets_info_album_label),
        BatchField.Genre to stringResource(R.string.sheets_info_genre_label),
        BatchField.Year to stringResource(R.string.sheets_info_year_label),
        BatchField.Disc to stringResource(R.string.sheets_info_disc_label),
        BatchField.Title to stringResource(R.string.sheets_info_title_label),
    )
    val empty = stringResource(R.string.batch_tag_empty_value)
    val n = plan.toWrite.size
    Text(stringResource(R.string.batch_tag_preview_title), style = MaterialTheme.typography.titleLarge)
    Text(pluralStringResource(R.plurals.batch_tag_preview_count, n, n), style = MaterialTheme.typography.titleSmall)
    plan.summary().forEach { s ->
        Text(
            pluralStringResource(R.plurals.batch_tag_summary_line, s.songCount, labels.getValue(s.field), s.after, s.songCount),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (plan.coverCount > 0) Text(pluralStringResource(R.plurals.batch_tag_cover_line, plan.coverCount, plan.coverCount), style = MaterialTheme.typography.bodyMedium)
    if (folder != null) {
        Text(stringResource(R.string.album_lookup_preview_folder, folder.dir), style = MaterialTheme.typography.bodyMedium)
        if (folder.replaceExisting) Text(stringResource(R.string.album_lookup_preview_folder_replace), style = MaterialTheme.typography.bodySmall)
    }
    if (plan.unchanged > 0) Text(pluralStringResource(R.plurals.batch_tag_unchanged, plan.unchanged, plan.unchanged), style = MaterialTheme.typography.bodySmall)
    SkippedSummary(skipped)
    plan.toWrite.take(MAX_PREVIEW_SONGS).forEach { item ->
        Column(Modifier.padding(top = 4.dp)) {
            Text(item.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
            item.changes.forEach { c ->
                Text(
                    "${labels.getValue(c.field)}: ${c.before.ifEmpty { empty }} → ${c.after}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
    if (n > MAX_PREVIEW_SONGS) Text(pluralStringResource(R.plurals.batch_tag_more, n - MAX_PREVIEW_SONGS, n - MAX_PREVIEW_SONGS), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ReportBody(report: BatchReport, unchanged: Int, folderResult: FolderCoverResult?, folder: FolderCoverRequest?) {
    Text(stringResource(R.string.batch_tag_report_title), style = MaterialTheme.typography.titleLarge)
    val attempted = report.entries.size - report.count(FileOutcome.Skipped)
    Text(stringResource(R.string.batch_tag_report_done, report.succeeded, attempted), style = MaterialTheme.typography.titleSmall)
    if (unchanged > 0) Text(pluralStringResource(R.plurals.batch_tag_unchanged, unchanged, unchanged), style = MaterialTheme.typography.bodySmall)
    if (folder != null) {
        val failed = folderResult !is FolderCoverResult.Saved
        Text(
            stringResource(
                when (folderResult) {
                    is FolderCoverResult.Saved -> R.string.album_lookup_report_folder_saved
                    is FolderCoverResult.Exists -> R.string.album_lookup_report_folder_exists
                    is FolderCoverResult.Refused -> R.string.album_lookup_report_folder_no_access
                    else -> R.string.album_lookup_report_folder_failed
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val problems = report.entries.filter { it.outcome != FileOutcome.Written }
    val ok = report.entries.filter { it.outcome == FileOutcome.Written }
    (problems + ok.take(MAX_REPORT_OK_ROWS)).forEach { e ->
        val text = e.problem?.takeIf { e.outcome == FileOutcome.WriteFailed || e.outcome == FileOutcome.Skipped }
            ?.let { tagProblemMessage(it) }
            ?: stringResource(
                when (e.outcome) {
                    FileOutcome.Written -> R.string.batch_tag_report_ok
                    FileOutcome.WriteFailed -> R.string.batch_tag_report_write_failed
                    FileOutcome.LibraryFailed -> R.string.batch_tag_report_library_failed
                    FileOutcome.Skipped -> R.string.batch_tag_report_skipped
                    FileOutcome.NeedsRepair -> R.string.batch_tag_report_needs_repair
                },
            )
        Column(Modifier.padding(top = 2.dp)) {
            Text(e.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                color = if (e.outcome == FileOutcome.Written) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
        }
    }
    if (ok.size > MAX_REPORT_OK_ROWS) Text(pluralStringResource(R.plurals.batch_tag_more, ok.size - MAX_REPORT_OK_ROWS, ok.size - MAX_REPORT_OK_ROWS), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun BatchTextField(
    label: Int,
    value: String,
    enabled: Boolean,
    isError: Boolean = false,
    number: Boolean = false,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        enabled = enabled,
        isError = isError,
        supportingText = if (isError) ({ Text(stringResource(R.string.tag_edit_error_number)) }) else null,
        singleLine = true,
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        modifier = modifier,
    )
}

private fun formatSize(bytes: Int): String =
    if (bytes >= 1024 * 1024) "%.1f MB".format(bytes / (1024.0 * 1024.0)) else "${maxOf(1, bytes / 1024)} KB"

/** Reads at most [max] + 1 bytes (so an oversize image is detected without loading all of it), null on failure. */
private fun readBounded(context: android.content.Context, uri: Uri, max: Int): ByteArray? = try {
    context.contentResolver.openInputStream(uri)?.use { input ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (total <= max) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            total += n
        }
        out.toByteArray()
    }
} catch (_: Exception) {
    null
}

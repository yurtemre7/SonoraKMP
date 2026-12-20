package de.yurtemre.sonora.ui.screens.settings.library

import android.os.Build
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.files.FileService
import de.yurtemre.sonora.lookup.AlbumApplyJob
import de.yurtemre.sonora.lookup.AlbumBatchApplier
import de.yurtemre.sonora.lookup.BatchApplyState
import de.yurtemre.sonora.lookup.FolderChoice
import de.yurtemre.sonora.permissions.MediaPermissions
import de.yurtemre.sonora.permissions.TagAccessDialogs
import de.yurtemre.sonora.permissions.rememberAskedUpFront
import de.yurtemre.sonora.permissions.rememberTagAccessFixer
import de.yurtemre.sonora.platform.TagFileAccess
import de.yurtemre.sonora.ui.sheets.SkippedSummary
import de.yurtemre.sonora.ui.sheets.batchGrant
import de.yurtemre.sonora.ui.sheets.fixFor
import de.yurtemre.sonora.ui.sheets.grantLabel
import de.yurtemre.sonora.shared.fileops.FolderCover
import de.yurtemre.sonora.shared.fileops.FolderCoverResult
import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.library.BatchField
import de.yurtemre.sonora.shared.library.BatchTarget
import de.yurtemre.sonora.shared.metadata.AlbumApplyPlan
import de.yurtemre.sonora.shared.metadata.AlbumApplyRequest
import de.yurtemre.sonora.shared.metadata.AlbumBatchApply
import de.yurtemre.sonora.shared.metadata.CombinedApplyReport
import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.metadata.AlbumReview
import org.koin.compose.koinInject

/** One album of the combined preview: the read files, the owner's cover choices and the resulting plan. */
private class AlbumEntry(
    val request: AlbumApplyRequest,
    val loaded: List<TagFileAccess.Loaded>,
    val folderDir: String?,
    val existingFolder: String?,
) {
    var embed by mutableStateOf(request.coverImageUrl != null)
    var saveFolder by mutableStateOf(false)
    var replaceConfirmed by mutableStateOf(false)

    val editable get() = loaded.filter { it.editable }
    val needAccess get() = loaded.count { it.needsAccess }
    val unreadable get() = loaded.count { !it.editable } - needAccess
    val skipped get() = loaded.filter { !it.editable }

    fun plan(): AlbumApplyPlan = AlbumBatchApply.plan(
        request, editable.map { BatchTarget(it.song.id, it.song.title, it.tags!!) }, embed, unreadable, needAccess,
    )

    /** A ticked `folder.jpg` counts only with a cover, one folder and access; replacing needs its own tick. */
    fun folderChoice(hasAccess: Boolean): FolderChoice? {
        val dir = folderDir ?: return null
        if (!saveFolder || request.coverImageUrl == null || !hasAccess) return null
        return FolderChoice(dir, replaceExisting = existingFolder != null)
    }

    fun folderBlocked(hasAccess: Boolean): Boolean =
        saveFolder && hasAccess && folderDir != null && existingFolder != null && !replaceConfirmed

    fun job(hasAccess: Boolean): AlbumApplyJob = AlbumApplyJob(
        plan = plan(),
        songs = loaded.associate { it.song.id to it.song },
        skipped = skipped,
        folder = folderChoice(hasAccess),
    )
}

/**
 * *Apply N selected* (D-118): ONE combined preview of every selected album (each album's field changes, track titles,
 * cover embed and optional `folder.jpg` with the single sheet's rules, the file count per album and in total), then a
 * single *Write to N files*. Access follows D-121: All files access is asked when the sheet opens (API 30+) and then
 * nothing more is asked; without it, the system's write prompt covers every file once, before anything is written. Writing runs in [AlbumBatchApplier] on an app-level scope; this sheet
 * shows its progress and the one combined report, also when reopened.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumBatchApplySheet(targets: List<Pair<AlbumReview, AlbumGroup>>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val applier: AlbumBatchApplier = koinInject()
    val files: FileService = koinInject()
    val state by applier.state.collectAsStateWithLifecycle()
    // While writing, back and swipe can't hide the sheet (the write goes on regardless; Cancel is the way out).
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || applier.state.value !is BatchApplyState.Writing },
    )

    var entries by remember { mutableStateOf<List<AlbumEntry>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var denied by remember { mutableStateOf(false) }
    var grantError by remember { mutableStateOf(false) }
    var askedLegacyAccess by remember { mutableStateOf(false) }
    var confirmAfterGrant by remember { mutableStateOf(false) }
    var askedUpFront by rememberAskedUpFront()
    // Filled below; the fixer can continue a confirm that waited for file access (API 24 to 29).
    val confirmRef = remember { arrayOfNulls<() -> Unit>(1) }
    val startRef = remember { arrayOfNulls<() -> Unit>(1) }
    val fixer = rememberTagAccessFixer(
        onChanged = { if (confirmAfterGrant) { confirmAfterGrant = false; confirmRef[0]?.invoke() } else reload++ },
        onMediaGranted = { startRef[0]?.invoke() },
        onMediaDenied = { denied = true },
        onMediaError = { grantError = true },
    )
    TagAccessDialogs(fixer, onDeclined = { confirmAfterGrant = false })
    LaunchedEffect(Unit) {
        if (!askedUpFront && Build.VERSION.SDK_INT >= 30 && !fixer.fileAccessGranted) {
            askedUpFront = true
            fixer.askUpFront()
        }
    }

    LaunchedEffect(reload, targets.map { it.first.key }) {
        if (applier.state.value !is BatchApplyState.Idle) return@LaunchedEffect
        val old = entries?.associateBy { it.request.key }
        entries = targets.mapNotNull { (review, album) ->
            val request = AlbumBatchApply.request(review, album) ?: return@mapNotNull null
            val songs = AlbumGrouper.sortTracks(album.songs)
            val dir = FolderCover.singleFolder(songs.map { it.filePath })
            AlbumEntry(request, TagFileAccess.load(context, songs), dir, dir?.let { files.existingFolderCover(it) }).also { e ->
                // Re-reading after a grant keeps what the owner already ticked.
                old?.get(request.key)?.let { o -> e.embed = o.embed; e.saveFolder = o.saveFolder; e.replaceConfirmed = o.replaceConfirmed }
            }
        }
    }

    fun launch() {
        val list = entries ?: return
        applier.start(list.map { it.job(fixer.fileAccessGranted) }.filter { it.plan.files > 0 || it.folder != null })
    }

    // Android 13+: the progress notification (with Cancel) needs POST_NOTIFICATIONS, asked right before writing; the
    // batch starts whatever the answer (progress then only shows in this sheet).
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { launch() }

    fun start() {
        val permission = MediaPermissions.notifications
        if (permission == null || MediaPermissions.hasNotifications(context)) launch()
        else notificationLauncher.launch(permission)
    }

    // Files writable only through the system prompt (no All files access): every one asked for once, before writing.
    fun promptUris(): List<Uri> = entries.orEmpty().flatMap { e ->
        val writes = e.plan().plan.toWrite.map { it.songId }.toSet()
        e.editable.filter { it.song.id in writes }.mapNotNull { it.mediaUri }
    }

    fun confirmWrite() {
        denied = false
        grantError = false
        val prompts = promptUris()
        if (prompts.isEmpty()) start() else fixer.requestMediaWrite(prompts)
    }
    confirmRef[0] = ::confirmWrite
    startRef[0] = ::start

    fun confirm() {
        // API 24 to 29: file access first, so the batch needs no per-file system prompt.
        if (Build.VERSION.SDK_INT < 30 && !fixer.fileAccessGranted && !askedLegacyAccess) {
            askedLegacyAccess = true
            confirmAfterGrant = true
            fixer.requestFileAccess()
            return
        }
        confirmWrite()
    }

    val writing = state is BatchApplyState.Writing
    ModalBottomSheet(
        onDismissRequest = { if (!writing) { applier.dismiss(); onDismiss() } },
        sheetState = sheetState,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).testTag("album_batch_apply_sheet"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (val s = state) {
                is BatchApplyState.Writing -> WritingBody(s) { applier.cancel() }
                is BatchApplyState.Done -> {
                    ReportBody(s.report)
                    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp).navigationBarsPadding(), horizontalArrangement = Arrangement.End) {
                        Button(onClick = { applier.dismiss(); onDismiss() }, modifier = Modifier.testTag("album_batch_apply_close")) {
                            Text(stringResource(R.string.batch_tag_close))
                        }
                    }
                }
                BatchApplyState.Idle -> {
                    val list = entries
                    if (list == null) {
                        Text(pluralStringResource(R.plurals.album_batch_combined_title, targets.size, targets.size), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.batch_tag_reading), style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 24.dp))
                        return@Column
                    }
                    PreviewBody(list, fixer.fileAccessGranted, onAllowAccess = { fixer.requestFileAccess() })
                    val plans = list.map { it.plan() }
                    val total = plans.sumOf { it.files }
                    val folders = list.count { it.folderChoice(fixer.fileAccessGranted) != null }
                    val blocked = list.any { it.folderBlocked(fixer.fileAccessGranted) }
                    val needAccess = list.sumOf { it.needAccess }
                    if (denied) Text(stringResource(R.string.tag_edit_permission_denied), color = MaterialTheme.colorScheme.error)
                    if (grantError) Text(stringResource(R.string.batch_tag_grant_error), color = MaterialTheme.colorScheme.error)
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 16.dp).navigationBarsPadding(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        TextButton(onClick = onDismiss) { Text(stringResource(R.string.tag_edit_cancel)) }
                        val canWrite = (total > 0 || folders > 0) && !blocked
                        val label = if (total == 0) stringResource(R.string.album_lookup_confirm_folder_only)
                        else pluralStringResource(R.plurals.batch_tag_confirm, total, total)
                        if (needAccess > 0) {
                            // What is writable already can go now; the rest follows after the grant and a re-read.
                            if (canWrite) {
                                TextButton(onClick = ::confirm, modifier = Modifier.testTag("album_batch_apply_confirm")) { Text(label) }
                            }
                            val g = batchGrant(list.flatMap { it.loaded })
                            Button(onClick = { g?.let { fixer.fixFor(it) } }, enabled = g != null, modifier = Modifier.testTag("album_batch_apply_access")) {
                                Text(g?.grant?.let { grantLabel(it) } ?: stringResource(R.string.album_lookup_folder_allow))
                            }
                        } else {
                            Button(onClick = ::confirm, enabled = canWrite, modifier = Modifier.testTag("album_batch_apply_confirm")) { Text(label) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewBody(list: List<AlbumEntry>, hasAccess: Boolean, onAllowAccess: () -> Unit) {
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
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall
    val total = list.sumOf { it.plan().files }
    Text(pluralStringResource(R.plurals.album_batch_combined_title, list.size, list.size), style = MaterialTheme.typography.titleLarge)
    Text(pluralStringResource(R.plurals.album_batch_combined_total, total, total), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.album_batch_combined_hint), style = small, color = muted)
    list.forEach { e ->
        val p = e.plan()
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text(e.request.albumName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(pluralStringResource(R.plurals.album_batch_album_files, p.files, p.files), style = MaterialTheme.typography.labelLarge, color = muted)
        // Every field change per value, then each title change: the same "Field: old → new" lines as the batch preview.
        p.plan.items.flatMap { it.changes }.filter { it.field != BatchField.Title }.groupBy { Triple(it.field, it.before, it.after) }.keys
            .forEach { (field, before, after) -> Text("${labels.getValue(field)}: ${before.ifEmpty { empty }} → $after", style = small) }
        p.plan.items.forEach { item ->
            item.changes.filter { it.field == BatchField.Title }.forEach { c ->
                Text("${labels.getValue(BatchField.Title)}: ${c.before.ifEmpty { empty }} → ${c.after}", style = small)
            }
        }
        if (p.plan.unchanged > 0) Text(pluralStringResource(R.plurals.batch_tag_unchanged, p.plan.unchanged, p.plan.unchanged), style = small, color = muted)
        SkippedSummary(e.skipped, style = small)
        if (e.request.coverImageUrl != null) {
            CheckRow(e.embed, stringResource(R.string.album_lookup_embed), "album_batch_apply_embed") { e.embed = it }
            when {
                e.folderDir == null -> Text(stringResource(R.string.album_lookup_folder_multi), style = small, color = muted)
                !hasAccess -> {
                    Text(stringResource(R.string.album_lookup_folder_need_access), style = small, color = muted)
                    TextButton(onClick = onAllowAccess) { Text(stringResource(R.string.album_lookup_folder_allow)) }
                }
                else -> {
                    CheckRow(e.saveFolder, stringResource(R.string.album_lookup_folder), "album_batch_apply_folder") { e.saveFolder = it }
                    if (e.existingFolder != null) {
                        Text(stringResource(R.string.album_lookup_folder_exists), style = small, color = muted)
                        if (e.saveFolder) {
                            CheckRow(e.replaceConfirmed, stringResource(R.string.album_lookup_folder_replace), "album_batch_apply_replace") { e.replaceConfirmed = it }
                        }
                    }
                }
            }
        }
    }
    if (list.any { it.request.coverImageUrl != null }) Text(stringResource(R.string.album_lookup_personal_use), style = small, color = muted)
}

@Composable
private fun WritingBody(s: BatchApplyState.Writing, onCancel: () -> Unit) {
    Text(stringResource(R.string.batch_tag_title_writing), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.album_batch_writing_album, s.album, (s.albumsDone + 1).coerceAtMost(s.albumsTotal), s.albumsTotal), style = MaterialTheme.typography.bodyMedium)
    LinearProgressIndicator(
        progress = { if (s.filesTotal == 0) 0f else s.filesDone.toFloat() / s.filesTotal },
        modifier = Modifier.fillMaxWidth(),
    )
    Text(stringResource(R.string.batch_tag_writing, s.filesDone, s.filesTotal), style = MaterialTheme.typography.bodySmall)
    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp).navigationBarsPadding(), horizontalArrangement = Arrangement.End) {
        if (s.cancelling) Text(stringResource(R.string.album_batch_cancelling), style = MaterialTheme.typography.bodySmall)
        else TextButton(onClick = onCancel, modifier = Modifier.testTag("album_batch_apply_cancel")) { Text(stringResource(R.string.tag_edit_cancel)) }
    }
}

@Composable
private fun ReportBody(report: CombinedApplyReport) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val error = MaterialTheme.colorScheme.error
    val small = MaterialTheme.typography.bodySmall
    val albums = report.results.size + report.notStarted.size
    Text(stringResource(R.string.batch_tag_report_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.album_batch_report_summary, report.applied, albums), style = MaterialTheme.typography.titleSmall)
    if (report.cancelled) {
        Text(pluralStringResource(R.plurals.album_batch_report_not_started, report.notStarted.size, report.notStarted.size), style = small, color = muted)
    }
    report.results.forEach { r ->
        Column(Modifier.padding(top = 4.dp)) {
            Text(r.albumName, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (r.coverFailed) {
                Text(stringResource(R.string.album_batch_report_cover_failed), style = small, color = error)
            } else {
                Text(stringResource(R.string.album_batch_report_line, r.written, r.failed, r.skipped), style = small, color = if (r.applied) muted else error)
            }
            if (r.folderRequested) {
                Text(
                    stringResource(
                        when (r.folder) {
                            is FolderCoverResult.Saved -> R.string.album_lookup_report_folder_saved
                            is FolderCoverResult.Exists -> R.string.album_lookup_report_folder_exists
                            is FolderCoverResult.Refused -> R.string.album_lookup_report_folder_no_access
                            else -> R.string.album_lookup_report_folder_failed
                        },
                    ),
                    style = small,
                    color = if (r.folderSaved) muted else error,
                )
            }
            Text(
                stringResource(if (r.applied) R.string.album_batch_report_applied else R.string.album_batch_report_kept),
                style = small,
                color = if (r.applied) MaterialTheme.colorScheme.primary else muted,
            )
        }
    }
    report.notStarted.forEach { name -> Text(name, style = small, color = muted, maxLines = 1) }
}

@Composable
private fun CheckRow(checked: Boolean, label: String, tag: String, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp))
    }
}

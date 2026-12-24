package de.yurtemre.sonora.ui.sheets

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.permissions.TagAccessFixer
import de.yurtemre.sonora.platform.TagFileAccess
import de.yurtemre.sonora.shared.fileops.AccessGrant
import de.yurtemre.sonora.shared.fileops.TagProblem

/** The editors' message for [problem] (D-121): one specific sentence per reason, with its detail where it helps. */
@Composable
fun tagProblemMessage(problem: TagProblem, grant: AccessGrant? = null): String = when (problem.kind) {
    TagProblem.Kind.NoAccess -> when {
        grant == AccessGrant.SafTree -> stringResource(R.string.tag_problem_folder)
        grant == AccessGrant.LegacyWrite -> stringResource(R.string.tag_problem_no_access_legacy)
        grant == AccessGrant.MediaStoreWrite -> stringResource(R.string.tag_problem_media_prompt)
        grant == null && problem.detail != null -> stringResource(R.string.tag_problem_no_access_detail, problem.detail.orEmpty())
        else -> stringResource(R.string.tag_problem_no_access)
    }
    TagProblem.Kind.RestartToApply -> stringResource(R.string.tag_problem_restart)
    TagProblem.Kind.UnsupportedFormat ->
        stringResource(R.string.tag_problem_unsupported, problem.format ?: stringResource(R.string.diag_format_unknown))
    TagProblem.Kind.Missing -> stringResource(R.string.tag_problem_missing)
    TagProblem.Kind.IoError -> stringResource(R.string.tag_problem_io, problem.detail.orEmpty())
    TagProblem.Kind.Unreadable -> stringResource(R.string.tag_problem_unreadable, problem.detail.orEmpty())
    TagProblem.Kind.NeedsRepair -> stringResource(R.string.tag_edit_needs_repair)
    TagProblem.Kind.VirtualTrack -> stringResource(R.string.tag_problem_virtual)
    TagProblem.Kind.Damaged -> stringResource(R.string.tag_problem_damaged)
    TagProblem.Kind.AudioAtRisk -> stringResource(R.string.tag_problem_audio_at_risk)
    TagProblem.Kind.ChangedWhileEditing -> stringResource(R.string.tag_problem_changed)
}

/** The button label that asks for [grant]. */
@Composable
fun grantLabel(grant: AccessGrant): String = stringResource(
    when (grant) {
        AccessGrant.AllFiles -> R.string.file_access_allow_all
        AccessGrant.RestartToApply -> R.string.file_access_restart
        AccessGrant.LegacyWrite -> R.string.album_lookup_folder_allow
        AccessGrant.SafTree -> R.string.file_access_pick_folder
        AccessGrant.MediaStoreWrite -> R.string.file_access_allow_change
    },
)

/**
 * Why songs of a batch are left out, one line per reason (D-121): those that need access (the caller shows the
 * grant button), unsupported formats with their names, missing files, unreadable tags and I/O failures with the first
 * cause, CUE tracks and unfinished repairs.
 */
@Composable
fun SkippedSummary(skipped: List<TagFileAccess.Loaded>, style: TextStyle = MaterialTheme.typography.bodySmall) {
    val error = MaterialTheme.colorScheme.error
    val needAccess = skipped.count { it.needsAccess }
    if (needAccess > 0) Text(pluralStringResource(R.plurals.batch_tag_needs_access, needAccess, needAccess), style = MaterialTheme.typography.bodyMedium)
    val byKind = skipped.filter { !it.needsAccess }.groupBy { it.problem?.kind ?: TagProblem.Kind.NoAccess }
    byKind.forEach { (kind, items) ->
        val n = items.size
        val first = items.first().problem
        val text = when (kind) {
            TagProblem.Kind.UnsupportedFormat ->
                pluralStringResource(R.plurals.batch_tag_skip_unsupported, n, n, items.mapNotNull { it.problem?.format }.distinct().joinToString())
            TagProblem.Kind.Missing -> pluralStringResource(R.plurals.batch_tag_skip_missing, n, n)
            TagProblem.Kind.Unreadable -> pluralStringResource(R.plurals.batch_tag_skip_unreadable, n, n, first?.detail.orEmpty())
            TagProblem.Kind.VirtualTrack -> pluralStringResource(R.plurals.batch_tag_skip_virtual, n, n)
            TagProblem.Kind.NeedsRepair -> pluralStringResource(R.plurals.batch_tag_skip_repair, n, n)
            TagProblem.Kind.IoError, TagProblem.Kind.ChangedWhileEditing ->
                pluralStringResource(R.plurals.batch_tag_skip_io, n, n, first?.detail.orEmpty())
            TagProblem.Kind.Damaged -> pluralStringResource(R.plurals.batch_tag_skip_unreadable, n, n, first?.detail.orEmpty())
            TagProblem.Kind.AudioAtRisk -> pluralStringResource(R.plurals.batch_tag_skip_audio_at_risk, n, n)
            TagProblem.Kind.NoAccess, TagProblem.Kind.RestartToApply ->
                pluralStringResource(R.plurals.batch_tag_needs_access, n, n)
        }
        Text(text, color = error, style = style)
    }
}

/** The grant a batch needs most: All files access first (it fixes everything at once), then a restart, then the rest. */
fun batchGrant(loaded: List<TagFileAccess.Loaded>): TagFileAccess.Loaded? {
    val needing = loaded.filter { it.needsAccess }
    val order = listOf(AccessGrant.AllFiles, AccessGrant.RestartToApply, AccessGrant.LegacyWrite, AccessGrant.SafTree, AccessGrant.MediaStoreWrite)
    return order.firstNotNullOfOrNull { g -> needing.firstOrNull { it.grant == g } }
}

/** Asks for what [item] needs through [fixer] (the folder picker starts at its folder). */
fun TagAccessFixer.fixFor(item: TagFileAccess.Loaded) {
    val g = item.grant ?: return
    fix(g, item.access?.readOnlyTreeUri ?: item.access?.treeUri, item.access?.path ?: item.song.filePath, listOfNotNull(item.access?.mediaUri))
}

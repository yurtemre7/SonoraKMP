package de.yurtemre.sonora.ui.screens.settings.library

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import de.yurtemre.sonora.shared.library.BatchTagFields
import de.yurtemre.sonora.ui.sheets.FolderCoverRequest
import java.io.File
import de.yurtemre.sonora.lookup.AlbumBatchApplier
import de.yurtemre.sonora.lookup.BatchApplyState
import de.yurtemre.sonora.shared.library.BatchField
import de.yurtemre.sonora.shared.metadata.AlbumBatchApply
import de.yurtemre.sonora.shared.metadata.ReviewProposal
import de.yurtemre.sonora.shared.metadata.proposal
import de.yurtemre.sonora.ui.components.AlbumArt
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.lookup.AlbumLookupController
import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.metadata.AlbumLookup
import de.yurtemre.sonora.shared.metadata.AlbumReview
import de.yurtemre.sonora.shared.metadata.BatchAlbumLookup
import de.yurtemre.sonora.shared.metadata.MatchQuality
import de.yurtemre.sonora.shared.metadata.ReviewStatus
import de.yurtemre.sonora.shared.metadata.StoredRelease
import de.yurtemre.sonora.shared.metadata.TrackMatch
import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.sheets.AlbumLookupApply
import de.yurtemre.sonora.ui.sheets.AlbumLookupSheet
import de.yurtemre.sonora.ui.sheets.BatchTagEditSheet
import de.yurtemre.sonora.ui.sheets.CoverChoiceSheet
import de.yurtemre.sonora.ui.sheets.StoredLookup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** The album a sheet works on: the stored row and the album's songs in the library now. */
private class Target(val review: AlbumReview, val album: AlbumGroup)

/**
 * Review matches (D-118): one row per album the batch lookup found something for, with the album's own cover next to
 * the fetched preview, the proposed release, its match label, and what Apply would change (album, album artist, year,
 * track titles). Values that differ only in letter case or diacritics are already fine and not offered; a row with
 * nothing left says *Already matches*. *Apply* (shown only when it has something to write) opens the single lookup
 * sheet on the stored release and then the batch tag preview; the row is marked applied only after that write
 * succeeded. *Choose cover* (only when the release has several front covers) picks the one Apply uses. *Skip* dismisses it. *Other release* and *Search yourself* open the single sheet on the stored results.
 *
 * *Select* ticks several rows (only rows Apply can write; *Select all strong matches* ticks every one whose song titles confirm a Strong match): *Apply N
 * selected* opens one combined preview and writes after its single confirm ([AlbumBatchApplySheet]); *Skip N selected*
 * dismisses them together.
 */
@Composable
fun AlbumLookupReviewRoute(onBack: () -> Unit) {
    val controller: AlbumLookupController = koinInject()
    val applier: AlbumBatchApplier = koinInject()
    val library: LibraryRepository = koinInject()
    val reviews by controller.reviews.collectAsStateWithLifecycle()
    val run by controller.run.collectAsStateWithLifecycle()
    val applyState by applier.state.collectAsStateWithLifecycle()
    val songs by library.songs.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val albums by produceState<Map<String, AlbumGroup>?>(null, songs) {
        value = withContext(Dispatchers.Default) { AlbumGrouper.build(songs).associateBy { it.key() } }
    }
    val open = remember(reviews) { reviews.filter { it.open }.sortedBy { it.albumName.lowercase() } }
    val running = run?.active == true

    val context = LocalContext.current
    var lookup by remember { mutableStateOf<Pair<Target, StoredLookup>?>(null) }
    // The open preview survives process death (e.g. while the owner grants file access on the system page): the row
    // key and the accepted choice are saved, the cover in a cache file, and the sheet is rebuilt from the library.
    var applyKey by rememberSaveable { mutableStateOf<String?>(null) }
    val prefillSaver = remember(context) { applySaver(File(context.cacheDir, PENDING_APPLY_COVER)) }
    var applyPrefill by rememberSaveable(stateSaver = prefillSaver) { mutableStateOf<AlbumLookupApply?>(null) }
    var coverKey by rememberSaveable { mutableStateOf<String?>(null) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var batchKeys by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }

    val known = albums
    val apply = applyKey?.let { k -> open.firstOrNull { it.key == k } }?.let { r -> known?.get(r.key)?.let { Target(r, it) } }
        ?.let { t -> applyPrefill?.let { t to it } }
    // A running lookup still changes the list: Select, Apply and Skip wait for it.
    val actionsEnabled = !running
    // Ticks follow the list: a row that was applied, skipped or became ineligible drops out of the selection.
    val eligible = remember(open, known) { open.filter { AlbumBatchApply.eligible(it, known?.get(it.key)) }.mapTo(HashSet()) { it.key } }
    val ticked = selected.intersect(eligible)
    // Rebuilt from the saved keys (also after process death): only rows still open and still eligible are written.
    val batch = batchKeys?.let { keys -> known?.let { k -> open.filter { it.key in keys && it.key in eligible }.mapNotNull { r -> k[r.key]?.let { r to it } } } }
    LaunchedEffect(open.isEmpty()) { if (open.isEmpty()) selecting = false }

    SettingsScaffold(
        stringResource(R.string.album_batch_review_title),
        onBack,
        actions = {
            if (open.isNotEmpty() && known != null) {
                TextButton(
                    onClick = { selecting = !selecting; if (!selecting) selected = emptySet() },
                    enabled = actionsEnabled || selecting,
                    modifier = Modifier.testTag("album_batch_select"),
                ) { Text(stringResource(if (selecting) R.string.album_batch_select_done else R.string.album_batch_select)) }
            }
        },
        bottomBar = {
            if (selecting) {
                Surface(tonalElevation = 3.dp) {
                    FlowRow(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { batchKeys = ArrayList(open.filter { it.key in ticked }.map { it.key }) },
                            enabled = actionsEnabled && ticked.isNotEmpty() && applyState is BatchApplyState.Idle,
                            modifier = Modifier.testTag("album_batch_apply_selected"),
                        ) { Text(pluralStringResource(R.plurals.album_batch_apply_selected, ticked.size, ticked.size)) }
                        OutlinedButton(
                            onClick = {
                                // The same set Apply takes: ticked rows that are still eligible.
                                val keys = ticked
                                scope.launch { controller.skipAll(keys) }
                                selected = emptySet()
                            },
                            enabled = actionsEnabled && ticked.isNotEmpty(),
                            modifier = Modifier.testTag("album_batch_skip_selected"),
                        ) { Text(pluralStringResource(R.plurals.album_batch_skip_selected, ticked.size, ticked.size)) }
                    }
                }
            }
        },
    ) {
        if (open.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    icon = Icons.Rounded.FactCheck,
                    title = stringResource(R.string.album_batch_review_empty_title),
                    subtitle = stringResource(R.string.album_batch_review_empty_sub),
                    modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                )
            }
        } else if (known != null) {
            item(key = "hint") { SettingsNote(stringResource(R.string.album_batch_review_sub)) }
            if (running) item(key = "busy") { SettingsNote(stringResource(R.string.album_batch_busy_note)) }
            if (selecting) {
                item(key = "strong") {
                    val strong = AlbumBatchApply.strongKeys(open, known)
                    TextButton(
                        onClick = { selected = selected + strong },
                        enabled = actionsEnabled && strong.isNotEmpty(),
                        modifier = Modifier.padding(horizontal = 8.dp).testTag("album_batch_select_strong"),
                    ) { Text(stringResource(R.string.album_batch_select_strong)) }
                }
            }
            items(open, key = { it.key }) { review ->
                val album = known[review.key]
                ReviewRow(
                    review = review,
                    album = album,
                    thumbOf = controller::thumb,
                    lookUpAgainEnabled = !running,
                    actionsEnabled = actionsEnabled,
                    selecting = selecting,
                    selectable = review.key in eligible,
                    checked = review.key in ticked,
                    onCheck = { on -> selected = if (on) selected + review.key else selected - review.key },
                    onApply = {
                        val best = review.best
                        if (album != null && best != null) {
                            lookup = Target(review, album) to StoredLookup(
                                choices = review.choices.map(StoredRelease::toScored),
                                open = best.toScored(),
                                tracklist = review.tracklist(),
                                coverImageUrl = review.coverImageUrl,
                                coverThumb = controller.thumb(review.key),
                                covers = review.covers,
                            )
                        }
                    },
                    onChooseCover = { coverKey = review.key },
                    onOther = {
                        if (album != null) lookup = Target(review, album) to StoredLookup(review.choices.map(StoredRelease::toScored), tracklist = review.tracklist())
                    },
                    onSkip = { scope.launch { controller.skip(review.key) } },
                    onLookUpAgain = { scope.launch { controller.lookUpAgain(review.key) } },
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            }
        }
        item(key = "attribution") { SettingsNote(stringResource(R.string.album_lookup_attribution)) }
    }

    coverKey?.let { k -> open.firstOrNull { it.key == k && it.hasCoverChoice } }?.let { review ->
        CoverChoiceSheet(
            albumName = review.albumName,
            covers = review.covers,
            selectedUrl = review.coverImageUrl,
            selectedPreview = remember(review.key) { controller.thumb(review.key) },
            enabled = actionsEnabled,
            onPick = { cover, preview ->
                coverKey = null
                scope.launch { controller.chooseCover(review.key, cover, preview) }
            },
            onDismiss = { coverKey = null },
        )
    }
    lookup?.let { (target, stored) ->
        AlbumLookupSheet(
            songs = target.album.songs,
            albumName = target.album.name.takeUnless { Placeholders.isUnknownAlbum(it) }.orEmpty(),
            albumArtist = target.album.artist.takeUnless { Placeholders.isUnknownArtist(it) }.orEmpty(),
            onApply = { a -> lookup = null; applyPrefill = a; applyKey = target.review.key },
            onDismiss = { lookup = null },
            stored = stored,
        )
    }
    apply?.let { (target, prefill) ->
        BatchTagEditSheet(
            songs = AlbumGrouper.sortTracks(target.album.songs),
            prefill = prefill,
            onDismiss = {
                applyKey = null
                applyPrefill = null
                runCatching { File(context.cacheDir, PENDING_APPLY_COVER).delete() } // the saved cover of the closed preview
            },
            onWritten = { report, folderSaved ->
                if (BatchAlbumLookup.applied(report, folderRequested = prefill.folder != null, folderSaved = folderSaved)) {
                    controller.markApplied(target.review.key)
                }
            },
        )
    }
    // The combined preview; reopened on its own while a batch started earlier is still writing or its report waits.
    val combined = batch
    if (combined != null || applyState !is BatchApplyState.Idle) {
        AlbumBatchApplySheet(
            targets = combined.orEmpty(),
            onDismiss = {
                if (applyState is BatchApplyState.Done || combined != null) { selected = emptySet(); selecting = false }
                batchKeys = null
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewRow(
    review: AlbumReview,
    album: AlbumGroup?,
    thumbOf: (String) -> ByteArray?,
    lookUpAgainEnabled: Boolean,
    actionsEnabled: Boolean,
    selecting: Boolean,
    selectable: Boolean,
    checked: Boolean,
    onCheck: (Boolean) -> Unit,
    onApply: () -> Unit,
    onChooseCover: () -> Unit,
    onOther: () -> Unit,
    onSkip: () -> Unit,
    onLookUpAgain: () -> Unit,
) {
    val thumb by produceState<ImageBitmap?>(null, review.key, review.lookedUpAtMs, review.coverImageUrl) {
        value = withContext(Dispatchers.IO) {
            thumbOf(review.key)?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
        }
    }
    val changed = !review.matches(album)
    val best = review.best
    val proposal = remember(review, album) { if (!changed && album != null) review.proposal(album) else null }
    val pending = review.status == ReviewStatus.Pending
    // Judged by the songs' own titles, also for rows stored before those were compared (D-135).
    val otherAlbum = proposal?.otherAlbum == true
    val quality = proposal?.quality ?: best?.let { AlbumLookup.quality(it.quality, null) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag("album_batch_row"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selecting) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = if (selectable && actionsEnabled) onCheck else null,
                    enabled = selectable && actionsEnabled,
                    modifier = Modifier.testTag("album_batch_check"),
                )
            }
            // The album's own cover (or its placeholder), then the Cover Art Archive preview the lookup found, if any.
            val local = album?.songs?.firstNotNullOfOrNull { it.artworkPath?.takeIf(String::isNotBlank) }
            AlbumArt(local, review.albumName, Modifier.size(56.dp), shape = RoundedCornerShape(8.dp), artist = review.albumArtist)
            val t = thumb
            if (t != null) {
                Image(
                    bitmap = t,
                    contentDescription = stringResource(R.string.mb_cover_thumb_description),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(review.albumName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2)
                Text(review.albumArtist, style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1)
            }
        }
        if (best != null) {
            Text(best.title, style = MaterialTheme.typography.bodyLarge)
            Text(releaseMeta(best), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Text(
            stringResource(
                when {
                    review.status == ReviewStatus.NoMatch -> R.string.album_batch_no_match
                    otherAlbum -> R.string.album_lookup_quality_other
                    quality == MatchQuality.Strong -> R.string.album_lookup_quality_strong
                    else -> R.string.album_lookup_quality_good
                },
            ),
            style = MaterialTheme.typography.labelMedium,
            color = if (pending && !otherAlbum) MaterialTheme.colorScheme.primary else muted,
        )
        if (changed) {
            Text(stringResource(R.string.album_batch_changed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        } else if (pending && proposal != null) {
            Diff(proposal, covers = review.covers.size)
        }
        if (!selecting) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    changed -> OutlinedButton(onClick = onLookUpAgain, enabled = lookUpAgainEnabled) {
                        Text(stringResource(R.string.album_batch_look_up_again))
                    }
                    pending -> {
                        // Apply is the clear primary action, and only there when it has something to write.
                        if (proposal?.canApply == true) {
                            FilledTonalButton(onClick = onApply, enabled = actionsEnabled, modifier = Modifier.testTag("album_batch_apply")) {
                                Text(stringResource(R.string.album_batch_apply))
                            }
                        }
                        if (otherAlbum) {
                            OutlinedButton(onClick = onLookUpAgain, enabled = lookUpAgainEnabled, modifier = Modifier.testTag("album_batch_look_up_again")) {
                                Text(stringResource(R.string.album_batch_look_up_again))
                            }
                        }
                        if (review.hasCoverChoice && !otherAlbum) {
                            TextButton(onClick = onChooseCover, enabled = actionsEnabled, modifier = Modifier.testTag("album_batch_choose_cover")) {
                                Text(stringResource(R.string.album_batch_choose_cover))
                            }
                        }
                        TextButton(onClick = onOther) { Text(stringResource(R.string.album_batch_other_release)) }
                    }
                    else -> OutlinedButton(onClick = onOther) { Text(stringResource(R.string.album_batch_search_yourself)) }
                }
                TextButton(onClick = onSkip, enabled = actionsEnabled, modifier = Modifier.testTag("album_batch_skip")) { Text(stringResource(R.string.album_batch_skip)) }
            }
        }
    }
}

/** Old → new for album, album artist and year (only real changes), then the track titles or why none are offered. */
@Composable
private fun Diff(p: ReviewProposal, covers: Int) {
    val empty = stringResource(R.string.batch_tag_empty_value)
    val style = MaterialTheme.typography.bodySmall
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (p.alreadyMatches) {
        Text(stringResource(R.string.album_batch_already_matches), style = style, color = muted, modifier = Modifier.testTag("album_batch_already_matches"))
        return
    }
    val labels = mapOf(
        BatchField.Album to R.string.sheets_info_album_label,
        BatchField.AlbumArtist to R.string.sheets_info_album_artist_label,
        BatchField.Year to R.string.sheets_info_year_label,
    )
    p.fields.forEach { c ->
        // Same "Field: old → new" line as the batch tag preview.
        Text("${stringResource(labels.getValue(c.field))}: ${c.before.ifEmpty { empty }} → ${c.after}", style = style)
    }
    val note = when (val m = p.match) {
        null -> stringResource(R.string.album_lookup_tracks_failed)
        is TrackMatch.TitlesDiffer -> stringResource(R.string.album_lookup_titles_differ)
        is TrackMatch.Matched -> if (p.titleChanges > 0) pluralStringResource(R.plurals.album_batch_titles_change, p.titleChanges, p.titleChanges) else null
        is TrackMatch.CountDiffers -> stringResource(R.string.album_lookup_count_differs, m.local, m.remote)
        TrackMatch.OrderDiffers -> stringResource(R.string.album_lookup_order_differs)
    }
    note?.let { Text(it, style = style) }
    (p.match as? TrackMatch.Matched)?.takeIf { !it.verified }?.let {
        Text(stringResource(R.string.album_lookup_titles_unverified, it.agreeing, it.titles.size), style = style, color = muted)
    }
    if (p.coverOffered) {
        Text(
            if (covers > 1) pluralStringResource(R.plurals.album_batch_covers_found, covers, covers) else stringResource(R.string.album_batch_cover_found),
            style = style,
            color = muted,
        )
    }
}

@Composable
private fun releaseMeta(r: StoredRelease): String {
    val tracks = r.trackCount?.let { pluralStringResource(R.plurals.album_lookup_tracks, it, it) }
    return listOfNotNull(r.artist.takeIf { it.isNotBlank() }, r.year?.toString(), tracks, r.country, r.format).joinToString(" · ")
}

private const val PENDING_APPLY_COVER = "album_apply_pending_cover.bin"

/**
 * Saves an accepted lookup choice with the screen: fields, titles and flags in the saved state, the cover bytes (too
 * big for it) in [coverFile]. Restores null when the cover file is gone, so a stale choice is never written.
 */
private fun applySaver(coverFile: File) = Saver<AlbumLookupApply?, Any>(
    save = { a ->
        if (a == null) {
            runCatching { coverFile.delete() }
            null
        } else {
            val cover = a.embedCover ?: a.folder?.jpeg
            runCatching { if (cover != null) coverFile.writeBytes(cover) else coverFile.delete() }
            val f = a.fields
            arrayListOf(
                f.artist, f.albumArtist, f.album, f.genre, f.year, f.disc,
                a.titles.keys.toLongArray(), ArrayList(a.titles.values),
                a.embedCover != null, a.folder?.dir.orEmpty(), a.folder?.replaceExisting ?: false, cover != null,
            )
        }
    },
    restore = { saved ->
        runCatching {
            val l = saved as List<*>
            val hasCover = l[11] as Boolean
            val cover = if (hasCover) coverFile.takeIf { it.isFile }?.readBytes() ?: return@runCatching null else null
            val ids = l[6] as LongArray
            @Suppress("UNCHECKED_CAST") val values = l[7] as List<String>
            val dir = l[9] as String
            AlbumLookupApply(
                fields = BatchTagFields(l[0] as String, l[1] as String, l[2] as String, l[3] as String, l[4] as String, l[5] as String),
                titles = ids.indices.associate { ids[it] to values[it] },
                embedCover = if (l[8] as Boolean) cover else null,
                folder = if (dir.isNotEmpty() && cover != null) FolderCoverRequest(dir, cover, l[10] as Boolean) else null,
            )
        }.getOrNull()
    },
)

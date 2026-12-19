package de.yurtemre.sonora.ui.screens.settings.library

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import de.yurtemre.sonora.shared.metadata.localTracks
import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.sheets.AlbumLookupApply
import de.yurtemre.sonora.ui.sheets.AlbumLookupSheet
import de.yurtemre.sonora.ui.sheets.BatchTagEditSheet
import de.yurtemre.sonora.ui.sheets.StoredLookup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** The album a sheet works on: the stored row and the album's songs in the library now. */
private class Target(val review: AlbumReview, val album: AlbumGroup)

/**
 * Review matches (D-118): one row per album the batch lookup found something for, with the proposed release, its
 * match label, a diff of album, album artist, year and track titles, and the cover preview. *Apply* opens the single
 * lookup sheet on the stored release (cover options, `folder.jpg` rules) and then the batch tag preview; the row is
 * marked applied only after that write succeeded. *Skip* dismisses it. *Other release* and *Search yourself* open the
 * single sheet on the stored results without a new search. A row whose album changed offers *Look up again* instead.
 */
@Composable
fun AlbumLookupReviewRoute(onBack: () -> Unit) {
    val controller: AlbumLookupController = koinInject()
    val library: LibraryRepository = koinInject()
    val reviews by controller.reviews.collectAsStateWithLifecycle()
    val run by controller.run.collectAsStateWithLifecycle()
    val songs by library.songs.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val albums by produceState<Map<String, AlbumGroup>?>(null, songs) {
        value = withContext(Dispatchers.Default) { AlbumGrouper.build(songs).associateBy { it.key() } }
    }
    val open = remember(reviews) { reviews.filter { it.open }.sortedBy { it.albumName.lowercase() } }
    val running = run?.active == true

    var lookup by remember { mutableStateOf<Pair<Target, StoredLookup>?>(null) }
    var apply by remember { mutableStateOf<Pair<Target, AlbumLookupApply>?>(null) }

    SettingsScaffold(stringResource(R.string.album_batch_review_title), onBack) {
        val known = albums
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
            items(open, key = { it.key }) { review ->
                val album = known[review.key]
                ReviewRow(
                    review = review,
                    album = album,
                    thumbOf = controller::thumb,
                    lookUpAgainEnabled = !running,
                    onApply = {
                        val best = review.best
                        if (album != null && best != null) {
                            lookup = Target(review, album) to StoredLookup(
                                choices = review.choices.map(StoredRelease::toScored),
                                open = best.toScored(),
                                tracklist = review.tracklist(),
                                coverImageUrl = review.coverImageUrl,
                                coverThumb = controller.thumb(review.key),
                            )
                        }
                    },
                    onOther = {
                        if (album != null) lookup = Target(review, album) to StoredLookup(review.choices.map(StoredRelease::toScored))
                    },
                    onSkip = { scope.launch { controller.skip(review.key) } },
                    onLookUpAgain = { scope.launch { controller.lookUpAgain(review.key) } },
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            }
        }
        item(key = "attribution") { SettingsNote(stringResource(R.string.album_lookup_attribution)) }
    }

    lookup?.let { (target, stored) ->
        AlbumLookupSheet(
            songs = target.album.songs,
            albumName = target.album.name.takeUnless { Placeholders.isUnknownAlbum(it) }.orEmpty(),
            albumArtist = target.album.artist.takeUnless { Placeholders.isUnknownArtist(it) }.orEmpty(),
            onApply = { a -> lookup = null; apply = target to a },
            onDismiss = { lookup = null },
            stored = stored,
        )
    }
    apply?.let { (target, prefill) ->
        BatchTagEditSheet(
            songs = AlbumGrouper.sortTracks(target.album.songs),
            prefill = prefill,
            onDismiss = { apply = null },
            onWritten = { report, folderSaved ->
                if (BatchAlbumLookup.applied(report, folderRequested = prefill.folder != null, folderSaved = folderSaved)) {
                    controller.markApplied(target.review.key)
                }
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
    onApply: () -> Unit,
    onOther: () -> Unit,
    onSkip: () -> Unit,
    onLookUpAgain: () -> Unit,
) {
    val thumb by produceState<ImageBitmap?>(null, review.key, review.lookedUpAtMs) {
        value = withContext(Dispatchers.IO) {
            thumbOf(review.key)?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
        }
    }
    val changed = !review.matches(album)
    val best = review.best
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag("album_batch_row"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val t = thumb
            if (t != null) {
                Image(
                    bitmap = t,
                    contentDescription = stringResource(R.string.mb_cover_thumb_description),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)),
                )
            } else {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh))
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
                    best?.quality == MatchQuality.Strong -> R.string.album_lookup_quality_strong
                    else -> R.string.album_lookup_quality_good
                },
            ),
            style = MaterialTheme.typography.labelMedium,
            color = if (review.status == ReviewStatus.Pending) MaterialTheme.colorScheme.primary else muted,
        )
        if (changed) {
            Text(stringResource(R.string.album_batch_changed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        } else if (review.status == ReviewStatus.Pending && best != null && album != null) {
            Diff(review, best, album)
            if (review.coverImageUrl != null) Text(stringResource(R.string.album_batch_cover_found), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                changed -> OutlinedButton(onClick = onLookUpAgain, enabled = lookUpAgainEnabled) {
                    Text(stringResource(R.string.album_batch_look_up_again))
                }
                review.status == ReviewStatus.Pending -> {
                    OutlinedButton(onClick = onApply, modifier = Modifier.testTag("album_batch_apply")) { Text(stringResource(R.string.album_batch_apply)) }
                    TextButton(onClick = onOther) { Text(stringResource(R.string.album_batch_other_release)) }
                }
                else -> OutlinedButton(onClick = onOther) { Text(stringResource(R.string.album_batch_search_yourself)) }
            }
            TextButton(onClick = onSkip, modifier = Modifier.testTag("album_batch_skip")) { Text(stringResource(R.string.album_batch_skip)) }
        }
    }
}

/** Old → new for album, album artist and year (only what changes), then the track titles or why none are offered. */
@Composable
private fun Diff(review: AlbumReview, best: StoredRelease, album: AlbumGroup) {
    val empty = stringResource(R.string.batch_tag_empty_value)
    val style = MaterialTheme.typography.bodySmall
    val oldYear = album.songs.mapNotNull { s -> s.year?.takeIf { it > 0 } }.distinct().sorted().joinToString(", ")
    val oldAlbumArtist = album.songs.mapNotNull { s -> s.albumArtist?.trim()?.takeUnless { Placeholders.isUnknownArtist(it) } }
        .distinct().joinToString(", ")
    listOf(
        Triple(R.string.sheets_info_album_label, album.name.takeUnless { Placeholders.isUnknownAlbum(it) }.orEmpty(), best.title),
        Triple(R.string.sheets_info_album_artist_label, oldAlbumArtist, best.artist),
        Triple(R.string.sheets_info_year_label, oldYear, best.year?.toString().orEmpty()),
    ).forEach { (label, old, new) ->
        if (new.isNotBlank() && new != old) {
            // Same "Field: old → new" line as the batch tag preview.
            Text("${stringResource(label)}: ${old.ifEmpty { empty }} → $new", style = style)
        }
    }
    val tracklist = review.tracklist()
    val note = when (val m = tracklist?.let { AlbumLookup.matchTracks(album.localTracks(), it.tracks) }) {
        null -> stringResource(R.string.album_lookup_tracks_failed)
        is TrackMatch.Matched -> {
            val n = album.songs.count { s -> m.titles[s.id]?.let { it != s.title } == true }
            if (n > 0) pluralStringResource(R.plurals.album_batch_titles_change, n, n) else null
        }
        is TrackMatch.CountDiffers -> stringResource(R.string.album_lookup_count_differs, m.local, m.remote)
        TrackMatch.OrderDiffers -> stringResource(R.string.album_lookup_order_differs)
    }
    note?.let { Text(it, style = style) }
}

@Composable
private fun releaseMeta(r: StoredRelease): String {
    val tracks = r.trackCount?.let { pluralStringResource(R.plurals.album_lookup_tracks, it, it) }
    return listOfNotNull(r.artist.takeIf { it.isNotBlank() }, r.year?.toString(), tracks, r.country, r.format).joinToString(" · ")
}

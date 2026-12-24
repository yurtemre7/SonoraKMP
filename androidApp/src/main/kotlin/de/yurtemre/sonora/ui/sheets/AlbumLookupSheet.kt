package de.yurtemre.sonora.ui.sheets

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.files.FileService
import de.yurtemre.sonora.permissions.StorageAccessRationale
import de.yurtemre.sonora.permissions.rememberStorageAccess
import de.yurtemre.sonora.shared.fileops.FolderCover
import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.library.BatchTagFields
import de.yurtemre.sonora.shared.library.TrackNumbers
import de.yurtemre.sonora.shared.metadata.AlbumLookup
import de.yurtemre.sonora.shared.metadata.CoverArtResult
import de.yurtemre.sonora.shared.metadata.CoverImage
import de.yurtemre.sonora.shared.metadata.ImageResult
import de.yurtemre.sonora.shared.metadata.LocalTrack
import de.yurtemre.sonora.shared.metadata.MatchQuality
import de.yurtemre.sonora.shared.metadata.MbReleaseSearchResult
import de.yurtemre.sonora.shared.metadata.MbTracklist
import de.yurtemre.sonora.shared.metadata.MbTracklistResult
import de.yurtemre.sonora.shared.metadata.MusicBrainzClient
import de.yurtemre.sonora.shared.metadata.ScoredRelease
import de.yurtemre.sonora.shared.metadata.TrackMatch
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.net.allowsOnline
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.navigation.LocalOpenOnlineSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import de.yurtemre.sonora.shared.library.CoverImage as LocalCoverImage

/** A `folder.jpg` the user chose to save; written by the batch sheet only after its confirm. */
class FolderCoverRequest(val dir: String, val jpeg: ByteArray, val replaceExisting: Boolean)

/** What the user accepted in the album lookup, handed to [BatchTagEditSheet] as its prefill (preview, then confirm). */
class AlbumLookupApply(
    val fields: BatchTagFields,
    val titles: Map<Long, String>,
    val embedCover: ByteArray?,
    val folder: FolderCoverRequest?,
)

/**
 * What the batch album lookup (D-118) already found for this album, so the sheet opens on it without a new search:
 * [open] (with its [tracklist] and cover) opens that release's detail, as *Apply* does; otherwise the stored [choices]
 * are listed, as *Other release* and *Search yourself* do. A [tracklist] without [open] only labels its release in the list.
 */
class StoredLookup(
    val choices: List<ScoredRelease>,
    val open: ScoredRelease? = null,
    val tracklist: MbTracklist? = null,
    val coverImageUrl: String? = null,
    val coverThumb: ByteArray? = null,
    /** Every front cover of [open]'s release, [coverImageUrl] among them; empty when only that one is known. */
    val covers: List<CoverImage> = emptyList(),
)

private sealed interface Stage {
    data object Intro : Stage
    data object Searching : Stage
    data class Choices(val items: List<ScoredRelease>) : Stage
    data object NoMatch : Stage
    data object Failed : Stage
    data class LoadingTracks(val release: ScoredRelease) : Stage
    data class Detail(val release: ScoredRelease, val tracklist: MbTracklist?) : Stage
}

private sealed interface CoverStage {
    data object Idle : CoverStage
    data object Busy : CoverStage

    /** [imageUrl] is the chosen cover, one of [covers] (which is empty for a row stored without the list). */
    data class Found(val imageUrl: String, val covers: List<CoverImage>) : CoverStage
    data object NotFound : CoverStage
    data object Failed : CoverStage
}

/**
 * "Look up album online" (ROADMAP §3.1, D-109). Every network step is an explicit tap: the release search, the
 * cover check (with a small preview of each front cover, to choose from) and the 500 px download when reviewing. Choosing a release only offers things: album, album artist,
 * year and per-track titles when the track count and order match and the songs' own titles do not speak against it, a cover to embed and a `folder.jpg` to save. The
 * result goes to [onApply], which opens the batch tag editor's preview; nothing is written before its confirm.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumLookupSheet(
    songs: List<Song>,
    albumName: String,
    albumArtist: String,
    onApply: (AlbumLookupApply) -> Unit,
    onDismiss: () -> Unit,
    stored: StoredLookup? = null,
) {
    val settings = koinInject<SettingsRepository>()
    val client = koinInject<MusicBrainzClient>()
    val files = koinInject<FileService>()
    val openSettings = LocalOpenOnlineSettings.current
    val current by settings.settings.collectAsStateWithLifecycle(initialValue = null)
    val lookupAllowed = current?.allowsOnline(OnlineFeature.MetadataLookup) == true
    val coverAllowed = current?.allowsOnline(OnlineFeature.CoverArt) == true
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val storage = rememberStorageAccess()
    StorageAccessRationale(storage)

    val ordered = remember(songs) { AlbumGrouper.sortTracks(songs) }
    val local = remember(ordered) {
        ordered.map { s ->
            val (disc, track) = TrackNumbers.split(s.trackNumber)
            LocalTrack(s.id, s.title, s.discNumber ?: disc, track)
        }
    }
    val folderDir = remember(songs) { FolderCover.singleFolder(songs.map { it.filePath }) }
    val existingFolder by produceState<String?>(null, folderDir) { value = folderDir?.let { files.existingFolderCover(it) } }

    val storedCover = remember(stored) {
        val url = stored?.coverImageUrl
        if (stored?.open == null || url == null) null
        else CoverStage.Found(url, stored.covers)
    }
    val previews = remember(stored) {
        CoverPreviews().also { p -> if (storedCover != null) stored?.coverThumb?.let { p.put(storedCover.imageUrl, it) } }
    }
    var stage by remember {
        mutableStateOf(
            when {
                stored?.open != null -> Stage.Detail(stored.open, stored.tracklist)
                stored != null && stored.choices.isNotEmpty() -> Stage.Choices(stored.choices)
                else -> Stage.Intro
            },
        )
    }
    var applyTags by remember { mutableStateOf(true) }
    var applyAnyway by remember { mutableStateOf(false) }
    // What the track lists loaded so far say about their releases, so the list shows it after *Back to results*.
    var checked by remember {
        mutableStateOf(
            stored?.tracklist?.let { mapOf(it.release.mbid to AlbumLookup.matchTracks(local, it.tracks)) }.orEmpty(),
        )
    }
    var cover by remember { mutableStateOf<CoverStage>(storedCover ?: CoverStage.Idle) }
    // A stored row has only its chosen cover's preview: the others are downloaded on *Show all covers*.
    var showCovers by remember { mutableStateOf(false) }
    var coverJob by remember { mutableStateOf<Job?>(null) }
    var embed by remember { mutableStateOf(storedCover != null) }
    var saveFolder by remember { mutableStateOf(false) }
    var replaceConfirmed by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    var imageError by remember { mutableStateOf(false) }

    fun search() {
        stage = Stage.Searching
        scope.launch {
            client.resume() // the user asked: a failure before (such as no connection) must not stand in the way
            stage = when (val r = client.searchReleases(albumName, albumArtist)) {
                is MbReleaseSearchResult.Found -> {
                    val ranked = AlbumLookup.rank(r.releases, albumName, albumArtist, local.size)
                    if (ranked.isEmpty()) Stage.NoMatch else Stage.Choices(ranked)
                }
                MbReleaseSearchResult.NotFound -> Stage.NoMatch
                MbReleaseSearchResult.Failed, MbReleaseSearchResult.Unavailable -> Stage.Failed
                MbReleaseSearchResult.Disabled -> Stage.Intro
            }
        }
    }

    fun choose(item: ScoredRelease) {
        stage = Stage.LoadingTracks(item)
        coverJob?.cancel() // an answer for the release left behind must not become this one's cover
        cover = CoverStage.Idle
        showCovers = false
        embed = false
        saveFolder = false
        replaceConfirmed = false
        imageError = false
        applyTags = true
        applyAnyway = false
        scope.launch {
            client.resume()
            val tl = (client.loadTracklist(item.release.mbid) as? MbTracklistResult.Found)?.tracklist
            if (tl != null) checked = checked + (item.release.mbid to AlbumLookup.matchTracks(local, tl.tracks))
            stage = Stage.Detail(item, tl)
        }
    }

    fun loadPreviews(covers: List<CoverImage>) {
        showCovers = true
        coverJob?.cancel()
        coverJob = scope.launch { client.resume(); previews.load(covers, client::previewBytes) }
    }

    fun checkCover(item: ScoredRelease) {
        cover = CoverStage.Busy
        coverJob?.cancel()
        coverJob = scope.launch {
            client.resume()
            cover = when (val r = client.findCovers(item.release.mbid)) {
                is CoverArtResult.Found -> CoverStage.Found(r.images.first().imageUrl, r.images)
                CoverArtResult.NotFound -> CoverStage.NotFound
                CoverArtResult.Failed, CoverArtResult.Unavailable -> CoverStage.Failed
                CoverArtResult.Disabled -> CoverStage.Idle
            }
            // Same tap: every front cover's preview, so there is something to choose from.
            (cover as? CoverStage.Found)?.let { showCovers = true; previews.load(it.covers, client::previewBytes) }
        }
    }

    ModalBottomSheet(onDismissRequest = { if (!reviewing) onDismiss() }, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).testTag("album_lookup_sheet"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.album_lookup_title), style = MaterialTheme.typography.titleLarge)
            Text(
                listOf(albumName, albumArtist).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
            )

            if (!lookupAllowed) {
                Note(stringResource(R.string.mb_lookup_online_off))
                TextButton(onClick = { onDismiss(); openSettings() }) { Text(stringResource(R.string.mb_lookup_open_settings)) }
            } else {
                when (val s = stage) {
                    Stage.Intro, Stage.Searching, Stage.NoMatch, Stage.Failed -> {
                        OutlinedButton(
                            onClick = ::search,
                            enabled = s != Stage.Searching,
                            modifier = Modifier.testTag("album_lookup_search"),
                        ) {
                            Text(stringResource(if (s == Stage.Searching) R.string.mb_lookup_busy else R.string.album_lookup_search))
                        }
                        when (s) {
                            Stage.NoMatch -> Note(stringResource(R.string.album_lookup_none))
                            Stage.Failed -> Note(stringResource(R.string.mb_lookup_failed))
                            else -> Note(stringResource(R.string.album_lookup_privacy_note))
                        }
                    }
                    is Stage.Choices -> {
                        Note(stringResource(R.string.album_lookup_pick))
                        s.items.forEach { item -> ReleaseRow(item, checked[item.release.mbid]) { choose(item) } }
                    }
                    is Stage.LoadingTracks -> Note(stringResource(R.string.album_lookup_loading_tracks))
                    is Stage.Detail -> {
                        val release = s.release.release
                        TextButton(onClick = {
                            val kept = stored?.choices.orEmpty()
                            if (kept.isNotEmpty()) stage = Stage.Choices(kept) else { stage = Stage.Intro; search() }
                        }) { Text(stringResource(R.string.album_lookup_back)) }
                        Text(release.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(releaseMeta(s.release), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        val match = remember(s.tracklist, local) { s.tracklist?.let { AlbumLookup.matchTracks(local, it.tracks) } }
                        val matched = match as? TrackMatch.Matched
                        when {
                            s.tracklist == null -> Note(stringResource(R.string.album_lookup_tracks_failed))
                            matched != null -> {
                                Note(pluralStringResource(R.plurals.album_lookup_match_ok, matched.titles.size, matched.titles.size))
                                if (!matched.verified) {
                                    Note(stringResource(R.string.album_lookup_titles_unverified, matched.agreeing, matched.titles.size))
                                }
                                CheckRow(applyTags, stringResource(R.string.album_lookup_apply_tags), "album_lookup_apply_tags") { applyTags = it }
                            }
                            match is TrackMatch.TitlesDiffer -> {
                                Text(
                                    stringResource(R.string.album_lookup_titles_differ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.testTag("album_lookup_titles_differ"),
                                )
                                // Only on an explicit tick: the titles may be translations the comparison can't know.
                                if (match.titles.isNotEmpty()) {
                                    CheckRow(applyAnyway, stringResource(R.string.album_lookup_apply_anyway), "album_lookup_apply_anyway") { applyAnyway = it }
                                }
                            }
                            match is TrackMatch.CountDiffers ->
                                Note(stringResource(R.string.album_lookup_count_differs, match.local, match.remote))
                            else -> Note(stringResource(R.string.album_lookup_order_differs))
                        }

                        Text(stringResource(R.string.album_lookup_cover_title), style = MaterialTheme.typography.titleSmall)
                        if (!coverAllowed) {
                            Note(stringResource(R.string.mb_cover_online_off))
                            TextButton(onClick = { onDismiss(); openSettings() }) { Text(stringResource(R.string.mb_lookup_open_settings)) }
                        } else {
                            val c = cover
                            if (c is CoverStage.Idle || c is CoverStage.Busy) {
                                OutlinedButton(
                                    onClick = { checkCover(s.release) },
                                    enabled = c == CoverStage.Idle,
                                    modifier = Modifier.testTag("album_lookup_cover_check"),
                                ) {
                                    Text(stringResource(if (c == CoverStage.Busy) R.string.mb_cover_busy else R.string.album_lookup_cover_check))
                                }
                                Note(stringResource(R.string.album_lookup_cover_privacy))
                            }
                            when (c) {
                                is CoverStage.Found -> {
                                    if (c.covers.size > 1 && showCovers) {
                                        CoverChoices(
                                            covers = c.covers,
                                            selectedUrl = c.imageUrl,
                                            previews = previews,
                                            enabled = !reviewing,
                                            onSelect = { picked, _ -> cover = c.copy(imageUrl = picked.imageUrl); imageError = false },
                                            onRetry = { loadPreviews(c.covers) },
                                        )
                                    } else {
                                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                            (previews[c.imageUrl] as? CoverPreview.Ready)?.let {
                                                Image(
                                                    bitmap = it.bitmap,
                                                    contentDescription = stringResource(R.string.mb_cover_thumb_description),
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.size(88.dp).clip(RoundedCornerShape(8.dp)),
                                                )
                                            }
                                            Note(stringResource(R.string.album_lookup_cover_found))
                                        }
                                        if (c.covers.size > 1) {
                                            TextButton(onClick = { loadPreviews(c.covers) }, modifier = Modifier.testTag("album_lookup_show_covers")) {
                                                Text(stringResource(R.string.album_lookup_covers_show_all))
                                            }
                                        }
                                    }
                                    CheckRow(embed, stringResource(R.string.album_lookup_embed), "album_lookup_embed") { embed = it }
                                    val dir = folderDir
                                    when {
                                        dir == null -> Note(stringResource(R.string.album_lookup_folder_multi))
                                        !storage.granted -> {
                                            Note(stringResource(R.string.album_lookup_folder_need_access))
                                            TextButton(onClick = { storage.request() }) { Text(stringResource(R.string.album_lookup_folder_allow)) }
                                        }
                                        else -> {
                                            CheckRow(saveFolder, stringResource(R.string.album_lookup_folder), "album_lookup_folder") { saveFolder = it }
                                            if (existingFolder != null) {
                                                Note(stringResource(R.string.album_lookup_folder_exists))
                                                if (saveFolder) {
                                                    CheckRow(replaceConfirmed, stringResource(R.string.album_lookup_folder_replace), "album_lookup_folder_replace") { replaceConfirmed = it }
                                                }
                                            }
                                        }
                                    }
                                    Note(stringResource(R.string.album_lookup_personal_use))
                                }
                                CoverStage.NotFound -> Note(stringResource(R.string.mb_cover_not_found))
                                CoverStage.Failed -> Note(stringResource(R.string.mb_cover_failed))
                                else -> {}
                            }
                        }

                        val coverReady = cover as? CoverStage.Found
                        val wantFolder = saveFolder && folderDir != null && storage.granted
                        val folderOk = !wantFolder || existingFolder == null || replaceConfirmed
                        val titles = when (match) {
                            is TrackMatch.Matched -> match.titles.takeIf { applyTags }
                            is TrackMatch.TitlesDiffer -> match.titles.takeIf { applyAnyway && it.isNotEmpty() }
                            else -> null
                        }
                        val anything = titles != null || (coverReady != null && (embed || wantFolder))
                        if (imageError) Text(stringResource(R.string.album_lookup_image_failed), color = MaterialTheme.colorScheme.error)
                        Button(
                            enabled = anything && folderOk && !reviewing,
                            onClick = {
                                imageError = false
                                reviewing = true
                                scope.launch {
                                    var jpeg: ByteArray? = null
                                    if (coverReady != null && (embed || wantFolder)) {
                                        client.resume()
                                        val img = client.fetchImage(coverReady.imageUrl) as? ImageResult.Ok
                                        if (img == null || LocalCoverImage.problem(img.bytes) != null) {
                                            imageError = true
                                            reviewing = false
                                            return@launch
                                        }
                                        jpeg = img.bytes
                                    }
                                    val folder = if (wantFolder && jpeg != null && folderDir != null &&
                                        LocalCoverImage.mimeOf(jpeg) == "image/jpeg"
                                    ) FolderCoverRequest(folderDir, jpeg, replaceExisting = existingFolder != null) else null
                                    reviewing = false
                                    onApply(
                                        AlbumLookupApply(
                                            fields = if (titles != null) AlbumLookup.fieldsFor(release) else BatchTagFields(),
                                            titles = titles.orEmpty(),
                                            embedCover = if (embed) jpeg else null,
                                            folder = folder,
                                        ),
                                    )
                                }
                            },
                            modifier = Modifier.testTag("album_lookup_review"),
                        ) {
                            Text(stringResource(if (reviewing) R.string.album_lookup_review_busy else R.string.album_lookup_review))
                        }
                    }
                }
            }

            Text(
                stringResource(R.string.album_lookup_attribution),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 16.dp).navigationBarsPadding(),
            )
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

@Composable
private fun releaseMeta(item: ScoredRelease): String {
    val r = item.release
    val tracks = r.trackCount?.let { pluralStringResource(R.plurals.album_lookup_tracks, it, it) }
    return listOfNotNull(
        r.artist.takeIf { it.isNotBlank() }, r.year?.toString(), tracks,
        r.country, r.format,
    ).joinToString(" · ")
}

/** [match] is null until the release's track list was loaded: names and a track count alone are never a strong match. */
@Composable
private fun ReleaseRow(item: ScoredRelease, match: TrackMatch?, onClick: () -> Unit) {
    val checked = if (match != null) AlbumLookup.quality(item.quality, match) else item.quality
    val quality = stringResource(
        if (match is TrackMatch.TitlesDiffer) R.string.album_lookup_quality_other
        else when (checked) {
            MatchQuality.Strong -> if (match == null) R.string.album_lookup_quality_unchecked else R.string.album_lookup_quality_strong
            MatchQuality.Good -> R.string.album_lookup_quality_good
            MatchQuality.Weak -> R.string.album_lookup_quality_weak
        },
    )
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp).testTag("album_lookup_release"),
    ) {
        Text(item.release.title, style = MaterialTheme.typography.bodyLarge)
        Text(releaseMeta(item), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            quality,
            style = MaterialTheme.typography.labelMedium,
            color = if (checked == MatchQuality.Weak) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        )
    }
}

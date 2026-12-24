package de.yurtemre.sonora.ui.sheets

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.TagEdit
import de.yurtemre.sonora.shared.metadata.CoverArtResult
import de.yurtemre.sonora.shared.metadata.CoverImage
import de.yurtemre.sonora.shared.metadata.ImageResult
import de.yurtemre.sonora.shared.metadata.MbCandidate
import de.yurtemre.sonora.shared.metadata.MbSearchResult
import de.yurtemre.sonora.shared.metadata.MusicBrainzClient
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.net.allowsOnline
import de.yurtemre.sonora.shared.scan.TagWriter
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.navigation.LocalOpenOnlineSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

private sealed interface LookupState {
    data object Idle : LookupState
    data object Busy : LookupState
    data class Results(val candidates: List<MbCandidate>) : LookupState
    data object NotFound : LookupState
    data object Failed : LookupState
}

private sealed interface CoverState {
    data object Idle : CoverState
    data object Busy : CoverState
    data class Results(val thumbs: List<Thumb>) : CoverState
    data object NotFound : CoverState
    data object Failed : CoverState
}

private class Thumb(val image: CoverImage, val bitmap: ImageBitmap?)

/**
 * "Look up on MusicBrainz" and "Find cover" for the tag editor (ROADMAP §3.1). Each button is one explicit user
 * action: a recording search for this song, then optionally the front covers of the chosen release. Picking a match
 * only prefills the editor through [onApply]; a picked cover is handed up through [onCoverChosen] and embedded when
 * the user saves. With a switch off nothing is sent and the section explains and links to Settings > Online features.
 */
@Composable
internal fun TagLookupSection(
    song: Song,
    edit: TagEdit,
    enabled: Boolean,
    coverChosen: Boolean,
    onApply: (MbCandidate) -> Unit,
    onCoverChosen: (ByteArray?) -> Unit,
    /** Closes the editor (it may ask first), then runs the given navigation. */
    onNavigateAway: (then: () -> Unit) -> Unit,
) {
    val settings = koinInject<SettingsRepository>()
    val client = koinInject<MusicBrainzClient>()
    val openSettings = LocalOpenOnlineSettings.current
    val current by settings.settings.collectAsStateWithLifecycle(initialValue = null)
    val lookupAllowed = current?.allowsOnline(OnlineFeature.MetadataLookup) == true
    val coverAllowed = current?.allowsOnline(OnlineFeature.CoverArt) == true
    val scope = rememberCoroutineScope()

    var lookup by remember(song.id) { mutableStateOf<LookupState>(LookupState.Idle) }
    var chosen by remember(song.id) { mutableStateOf<MbCandidate?>(null) }
    var cover by remember(song.id) { mutableStateOf<CoverState>(CoverState.Idle) }
    var coverBusy by remember(song.id) { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().testTag("mb_lookup_section"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            enabled = enabled && lookup != LookupState.Busy,
            onClick = {
                if (lookupAllowed) {
                    lookup = LookupState.Busy
                    scope.launch {
                        client.resume() // the user asked: a failure before (such as no connection) must not stand in the way
                        val result = client.searchRecordings(edit.title, edit.artist, edit.album, song.durationMs)
                        lookup = when (result) {
                            is MbSearchResult.Found -> LookupState.Results(result.candidates)
                            MbSearchResult.NotFound -> LookupState.NotFound
                            MbSearchResult.Failed -> LookupState.Failed
                            MbSearchResult.Disabled -> LookupState.Idle
                        }
                    }
                } else {
                    lookup = LookupState.Idle // the explanation below is already showing
                }
            },
            modifier = Modifier.testTag("mb_lookup_button"),
        ) {
            Text(stringResource(if (lookup == LookupState.Busy) R.string.mb_lookup_busy else R.string.mb_lookup_button))
        }

        if (!lookupAllowed) {
            Note(R.string.mb_lookup_online_off)
            TextButton(onClick = { onNavigateAway(openSettings) }) {
                Text(stringResource(R.string.mb_lookup_open_settings))
            }
        } else {
            when (val s = lookup) {
                is LookupState.Results -> {
                    Note(if (chosen == null) R.string.mb_lookup_pick else R.string.mb_lookup_applied)
                    s.candidates.forEach { c ->
                        CandidateRow(c, selected = c == chosen) {
                            chosen = c
                            cover = CoverState.Idle
                            onCoverChosen(null)
                            onApply(c)
                        }
                    }
                }
                LookupState.NotFound -> Note(R.string.mb_lookup_not_found)
                LookupState.Failed -> Note(R.string.mb_lookup_failed)
                else -> Note(R.string.mb_lookup_privacy_note)
            }
        }

        val release = chosen?.releaseMbid
        if (lookupAllowed && release != null) {
            OutlinedButton(
                enabled = enabled && !coverBusy && coverAllowed,
                onClick = {
                    coverBusy = true
                    cover = CoverState.Busy
                    scope.launch {
                        client.resume()
                        cover = loadThumbs(client, release)
                        coverBusy = false
                    }
                },
                modifier = Modifier.testTag("mb_cover_button"),
            ) {
                Text(stringResource(if (cover == CoverState.Busy) R.string.mb_cover_busy else R.string.mb_cover_button))
            }
            if (!coverAllowed) {
                Note(R.string.mb_cover_online_off)
                TextButton(onClick = { onNavigateAway(openSettings) }) {
                    Text(stringResource(R.string.mb_lookup_open_settings))
                }
            } else {
                when (val s = cover) {
                    is CoverState.Results -> {
                        Note(if (coverChosen) R.string.mb_cover_chosen else R.string.mb_cover_pick)
                        val bitmaps = remember(s) { s.thumbs.map { it.bitmap } }
                        CoverThumbs(
                            bitmaps, enabled = enabled, chosen = coverChosen,
                            fetch = { i ->
                                client.resume()
                                (client.fetchImage(s.thumbs[i].image.imageUrl) as? ImageResult.Ok)?.bytes?.takeIf { TagWriter.imageMime(it) != null }
                            },
                            onChosen = onCoverChosen,
                        )
                        if (coverChosen) {
                            TextButton(onClick = { onCoverChosen(null) }) { Text(stringResource(R.string.mb_cover_remove)) }
                        }
                    }
                    CoverState.NotFound -> Note(R.string.mb_cover_not_found)
                    CoverState.Failed -> Note(R.string.mb_cover_failed)
                    else -> Note(R.string.mb_cover_privacy_note)
                }
            }
        }
        Text(
            stringResource(R.string.mb_credit),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The covers to choose from; says which one is taken, that it is on its way, and when it could not be loaded. */
@Composable
internal fun CoverThumbs(
    thumbs: List<ImageBitmap?>,
    enabled: Boolean,
    chosen: Boolean,
    fetch: suspend (Int) -> ByteArray?,
    onChosen: (ByteArray) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var taken by remember(thumbs) { mutableStateOf<Int?>(null) }
    var loading by remember(thumbs) { mutableStateOf<Int?>(null) }
    var failed by remember(thumbs) { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        thumbs.forEachIndexed { i, bmp ->
            if (bmp != null) {
                val selected = chosen && taken == i
                Image(
                    bitmap = bmp,
                    contentDescription = stringResource(R.string.album_lookup_cover_option, i + 1, thumbs.size),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(88.dp).clip(RoundedCornerShape(8.dp))
                        .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else Modifier)
                        .selectable(selected, enabled = enabled && loading == null, role = Role.RadioButton) {
                            loading = i
                            failed = false
                            scope.launch {
                                val bytes = fetch(i)
                                loading = null
                                if (bytes == null) failed = true else { taken = i; onChosen(bytes) }
                            }
                        },
                )
            } else {
                Box(Modifier.size(88.dp))
            }
        }
    }
    if (loading != null) Note(R.string.mb_cover_loading)
    if (failed) Note(R.string.mb_cover_image_failed)
}

/** Front-cover thumbnails of [release], fetched one after another (the shared limiter spaces them out). */
private suspend fun loadThumbs(client: MusicBrainzClient, release: String): CoverState =
    when (val r = client.findCovers(release)) {
        is CoverArtResult.Found -> {
            val thumbs = r.images.map { img ->
                val bytes = (client.fetchImage(img.thumbUrl) as? ImageResult.Ok)?.bytes
                val bmp = bytes?.let {
                    withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
                }
                Thumb(img, bmp)
            }
            if (thumbs.any { it.bitmap != null }) CoverState.Results(thumbs) else CoverState.Failed
        }
        CoverArtResult.NotFound -> CoverState.NotFound
        CoverArtResult.Failed, CoverArtResult.Unavailable -> CoverState.Failed
        CoverArtResult.Disabled -> CoverState.Idle
    }

@Composable
private fun Note(res: Int) {
    Text(
        stringResource(res),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun CandidateRow(c: MbCandidate, selected: Boolean, onClick: () -> Unit) {
    val detail = listOf(c.album, c.year?.toString().orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp).testTag("mb_candidate"),
    ) {
        Text(
            c.title,
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            listOf(c.artist, detail).filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

package de.yurtemre.sonora.ui.screens.nowplaying

import de.yurtemre.sonora.ui.components.displayAlbum
import androidx.compose.foundation.layout.fillMaxSize
import de.yurtemre.sonora.ui.components.displayTitle
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.components.SectionHeader
import de.yurtemre.sonora.ui.components.SongRow
import de.yurtemre.sonora.ui.sheets.SongActionsHost
import de.yurtemre.sonora.ui.sheets.rememberSongActionsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/**
 * Related (UI-32): "From this album" and "More by this artist", both excluding the current song.
 * Tapping a row plays it within that section's list; a long press opens the song menu.
 */
@Composable
fun RelatedView(
    song: Song,
    onPlay: (song: Song, list: List<Song>) -> Unit,
    onOpenAlbum: (Song) -> Unit,
    onOpenArtist: (Song) -> Unit,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    library: LibraryRepository = koinInject(),
) {
    // Next to a podcast its other episodes, next to a song other songs.
    val songs by remember(library, song.id) {
        combine(library.songs, library.podcasts) { songs, podcasts -> if (podcasts.any { it.id == song.id }) podcasts else songs }
    }.collectAsStateWithLifecycle(initialValue = null)
    val haptics = LocalHapticFeedback.current
    val actions = rememberSongActionsState()
    AppThemedPopup {
        SongActionsHost(actions, snackbarHostState, onGoToAlbum = onOpenAlbum, onGoToArtist = onOpenArtist)
    }
    val related by produceState<Related?>(null, songs, song.id) {
        val all = songs ?: return@produceState
        value = withContext(Dispatchers.Default) { relatedTo(song, all) }
    }
    // Nothing to say before the library is there; the songs of the last one stay until the new ones are found.
    val (album, artist) = related ?: return
    if (album.isEmpty() && artist.isEmpty()) {
        EmptyState(icon = Icons.Outlined.Album, title = stringResource(R.string.related_empty), modifier = modifier.fillMaxSize())
        return
    }
    LazyColumn(modifier.fillMaxSize()) {
        if (album.isNotEmpty()) {
            item(key = "h-album") {
                SectionHeader(stringResource(R.string.related_from_album), count = album.size, trailing = {
                    IconButton(onClick = { onOpenAlbum(song) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.related_open_album))
                    }
                })
            }
            items(album, key = { "a-${it.id}" }) { s ->
                SongRow(
                    title = s.displayTitle(), artist = s.artist, durationMs = s.durationMs, trackNumber = s.trackNumber,
                    onClick = { haptics.performHapticFeedback(HapticFeedbackType.ContextClick); onPlay(s, album) },
                    onMoreClick = { actions.show(s) },
                    swipeActions = de.yurtemre.sonora.ui.components.rememberQueueSwipeActions(s, snackbarHostState),
                    modifier = Modifier.animateItem(),
                )
            }
        }
        if (artist.isNotEmpty()) {
            item(key = "h-artist") {
                SectionHeader(stringResource(R.string.related_more_by_artist), count = artist.size, trailing = {
                    IconButton(onClick = { onOpenArtist(song) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.related_open_artist))
                    }
                })
            }
            items(artist, key = { "r-${it.id}" }) { s ->
                SongRow(
                    title = s.displayTitle(), artist = displayAlbum(s.album), durationMs = s.durationMs, artwork = s.artworkPath, showArtwork = true,
                    onClick = { haptics.performHapticFeedback(HapticFeedbackType.ContextClick); onPlay(s, artist) },
                    onMoreClick = { actions.show(s) },
                    swipeActions = de.yurtemre.sonora.ui.components.rememberQueueSwipeActions(s, snackbarHostState),
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

private data class Related(val album: List<Song>, val artist: List<Song>)

private fun relatedTo(song: Song, songs: List<Song>): Related {
    val album = songs.filter {
        it.id != song.id && if (song.albumId != null) it.albumId == song.albumId
        else it.albumLower == song.albumLower && it.artistLower == song.artistLower
    }.sortedWith(compareBy({ it.discNumber ?: 0 }, { it.trackNumber ?: Int.MAX_VALUE }, { it.titleLower }))
    val albumIds = album.mapTo(HashSet()) { it.id }
    val artist = songs.filter { it.id != song.id && it.artistLower == song.artistLower && it.id !in albumIds }
        .sortedBy { it.titleLower }
    return Related(album, artist)
}

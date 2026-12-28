package de.yurtemre.sonora.ui.screens.podcasts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.queue.ResumeRule
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PodcastRepository
import de.yurtemre.sonora.shared.settings.RememberedPositionStore
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.components.ScreenExplainer
import de.yurtemre.sonora.ui.components.SectionHeader
import de.yurtemre.sonora.ui.components.SongRow
import de.yurtemre.sonora.ui.components.displayArtist
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.components.rememberQueueSwipeActions
import de.yurtemre.sonora.ui.components.rememberSelectionState
import de.yurtemre.sonora.ui.format.DurationFormat
import de.yurtemre.sonora.ui.navigation.albumKeyOf
import de.yurtemre.sonora.ui.navigation.artistKeyOf
import de.yurtemre.sonora.ui.screens.album.DetailSelectionBar
import de.yurtemre.sonora.ui.sheets.SongActionsHost
import de.yurtemre.sonora.ui.sheets.rememberSongActionsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import org.koin.compose.koinInject

data class PodcastsUi(
    val loaded: Boolean = false,
    /** Here by their length alone: the user has not said yet what they are. */
    val toCheck: List<Song> = emptyList(),
    val podcasts: List<Song> = emptyList(),
) {
    /** In the order on screen, which is the play order. */
    val all: List<Song> = toCheck + podcasts
}

class PodcastsViewModel(library: LibraryRepository, repo: PodcastRepository) : ViewModel() {
    val ui: StateFlow<PodcastsUi> = combine(library.podcasts, repo.rule) { songs, rule ->
        val (toCheck, checked) = songs.sortedWith(NEWEST_FIRST).partition(rule::isUnchecked)
        PodcastsUi(true, toCheck, checked)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PodcastsUi())

    private companion object {
        val NEWEST_FIRST = compareByDescending<Song> { it.dateAddedMs ?: 0L }.thenBy { it.titleLower }
    }
}

/**
 * Podcasts (LIB-34): the long files the library leaves out, newest first. Those that nobody has looked at yet are on top,
 * each with a way back to the library.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastsRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val playback: PlaybackConnection = koinInject()
    val library: LibraryRepository = koinInject()
    val repo: PodcastRepository = koinInject()
    val vm = viewModel { PodcastsViewModel(library, repo) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val player by playback.player.collectAsStateWithLifecycle()
    val actions = rememberSongActionsState()
    val snackbar = remember { SnackbarHostState() }
    val selection = rememberSelectionState()
    val moves = rememberPodcastMoves(snackbar)
    val left = rememberTimeLeft(ui.all, player.currentSong?.id, player.isPlaying)
    LaunchedEffect(ui.all) { if (ui.loaded) selection.keepOnly(ui.all.map { it.id }) }
    // They are on screen now, so the reminder has done its job; they stay on top until the user says what they are.
    LaunchedEffect(ui.toCheck) { if (ui.toCheck.isNotEmpty()) repo.putOff() }
    BackHandler(selection.active) { selection.clear() }

    @Composable
    fun PodcastRow(song: Song, modifier: Modifier = Modifier) {
        val artist = displayArtist(song.artist)
        val rest = left[song.filePath]
        SongRow(
            title = song.displayTitle(),
            artist = if (rest == null) artist
            else stringResource(R.string.podcasts_left, artist, timeLeftText(rest)),
            durationMs = song.durationMs,
            artwork = song.artworkPath,
            showArtwork = true,
            isPlaying = player.currentSong?.id == song.id,
            selected = selection.isSelected(song.id),
            selectionActive = selection.active,
            onClick = { if (!selection.onTap(song.id)) playback.playSong(song, ui.all) },
            onLongClick = { if (selection.active) selection.onLongPress(song.id) else actions.show(song) },
            onMoreClick = { actions.show(song) },
            swipeActions = rememberQueueSwipeActions(song, snackbar),
            modifier = modifier,
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.podcasts_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.nav_back)) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { if (selection.active) DetailSelectionBar(selection, ui.all, snackbar) },
    ) { padding ->
        when {
            !ui.loaded -> Box(Modifier.fillMaxSize().padding(padding))
            ui.all.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyState(
                    icon = Icons.Rounded.Podcasts,
                    title = stringResource(R.string.podcasts_empty_title),
                    subtitle = stringResource(R.string.podcasts_empty_subtitle),
                )
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                item(key = "explainer") { ScreenExplainer(stringResource(R.string.podcasts_explainer)) }
                if (ui.toCheck.isNotEmpty()) {
                    item(key = "check") {
                        SectionHeader(stringResource(R.string.podcasts_check_title), Modifier.animateItem(), count = ui.toCheck.size)
                    }
                    item(key = "check-all") {
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp).animateItem(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.podcasts_check_subtitle), Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { moves.keep(ui.toCheck) }) { Text(stringResource(R.string.podcasts_check_all)) }
                        }
                    }
                    items(ui.toCheck, key = { it.id }) { song ->
                        // Below the row, not beside it: the title is what tells a song from a podcast.
                        Column(Modifier.animateItem()) {
                            PodcastRow(song)
                            if (!selection.active) {
                                val label = stringResource(R.string.podcasts_check_song_cd, song.displayTitle())
                                TextButton(
                                    onClick = { moves.move(listOf(song), toPodcasts = false) },
                                    modifier = Modifier.padding(start = 68.dp, bottom = 4.dp).semantics { contentDescription = label },
                                ) { Text(stringResource(R.string.podcasts_check_song)) }
                            }
                        }
                    }
                    if (ui.podcasts.isNotEmpty()) item(key = "rest") {
                        SectionHeader(stringResource(R.string.podcasts_title), Modifier.animateItem(), count = ui.podcasts.size)
                    }
                }
                items(ui.podcasts, key = { it.id }) { song -> PodcastRow(song, Modifier.animateItem()) }
            }
        }
    }
    SongActionsHost(
        state = actions,
        snackbarHostState = snackbar,
        onSelect = { selection.onLongPress(it.id) },
        onGoToAlbum = { onNavigate(albumKeyOf(it)) },
        onGoToArtist = { onNavigate(artistKeyOf(it)) },
    )
}

/** In minutes, the last one counted as a whole: "1h 5m", "28m". */
@Composable
private fun timeLeftText(ms: Long): String {
    val minutes = (ms + 59_999) / 60_000
    return if (minutes < 60) stringResource(R.string.duration_part_minutes, minutes)
    else DurationFormat.compactText(LocalContext.current, minutes * 60)
}

/** How much is left of each podcast that was begun, by path; read again whenever the player goes on or stops. */
@Composable
private fun rememberTimeLeft(songs: List<Song>, currentId: Long?, isPlaying: Boolean): Map<String, Long> {
    val store: RememberedPositionStore = koinInject()
    val left by produceState(emptyMap<String, Long>(), songs, currentId, isPlaying) {
        store.load()
        while (true) {
            value = songs.mapNotNull { s ->
                ResumeRule.resumeFrom(store.peek(s.filePath), s.durationMs, isPodcast = true)?.let { s.filePath to s.durationMs - it }
            }.toMap()
            delay(REFRESH_MS) // the player notes its position on a pause and every few seconds
        }
    }
    return left
}

private const val REFRESH_MS = 5_000L

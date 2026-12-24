package de.yurtemre.sonora.ui.screens.browse

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.library.DecadeGroup
import de.yurtemre.sonora.shared.library.GenreGroup
import de.yurtemre.sonora.shared.library.GenreYearGrouper
import de.yurtemre.sonora.shared.library.SplitRules
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.ui.components.AlbumArt
import de.yurtemre.sonora.ui.components.SongRow
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.components.rememberQueueSwipeActions
import de.yurtemre.sonora.ui.components.rememberSelectionState
import de.yurtemre.sonora.ui.navigation.albumKeyOf
import de.yurtemre.sonora.ui.navigation.artistKeyOf
import de.yurtemre.sonora.ui.screens.album.DetailSelectionBar
import de.yurtemre.sonora.ui.sheets.SongActionsHost
import de.yurtemre.sonora.ui.sheets.rememberSongActionsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** Browse the local library by Genre (respecting configured genre splitting) or by Decade / Year. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GenreDecadeRoute(
    onBack: () -> Unit,
    onNavigate: (NavKey) -> Unit,
    library: LibraryRepository = koinInject(),
    playback: PlaybackConnection = koinInject(),
) {
    val songs by library.songs.collectAsStateWithLifecycle(null)
    val player by playback.player.collectAsStateWithLifecycle()
    val genreRules by SplitRules.genre.collectAsStateWithLifecycle()
    val groups by produceState<Pair<List<GenreGroup>, List<DecadeGroup>>?>(null, songs, genreRules) {
        val all = songs ?: return@produceState
        value = withContext(Dispatchers.Default) { GenreYearGrouper.genres(all, genreRules) to GenreYearGrouper.decades(all) }
    }
    val genres = groups?.first.orEmpty()
    val decades = groups?.second.orEmpty()
    val res = LocalResources.current
    val snackbar = remember { SnackbarHostState() }

    /** 0 = Genres, 1 = Decades. */
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var selectedGenre by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedDecade by rememberSaveable { mutableStateOf<Int?>(null) }
    var selectedYear by rememberSaveable { mutableStateOf<Int?>(null) }

    val activeGenre = selectedGenre?.let { name -> genres.firstOrNull { it.name == name } }
    val activeDecade = selectedDecade?.let { dec -> decades.firstOrNull { it.decade == dec } }
    val inDetail = activeGenre != null || activeDecade != null

    val detailSongs: List<Song> = when {
        activeGenre != null -> activeGenre.songs
        activeDecade != null -> {
            val y = selectedYear
            if (y != null) activeDecade.songs.filter { it.year == y } else activeDecade.songs
        }
        else -> emptyList()
    }
    val actions = rememberSongActionsState()

    fun closeDetail() {
        selectedGenre = null
        selectedDecade = null
        selectedYear = null
    }

    BackHandler(enabled = inDetail) { closeDetail() }
    // After the handler above, so back leaves the selection before the genre.
    val selection = rememberSelectionState()
    LaunchedEffect(detailSongs) { if (groups != null) selection.keepOnly(detailSongs.map { it.id }) }

    val title = when {
        activeGenre != null -> activeGenre.name
        activeDecade != null -> stringResource(R.string.browse_decade_label, activeDecade.decade)
        else -> stringResource(R.string.browse_genres_decades_title)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { if (inDetail) closeDetail() else onBack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { if (selection.active) DetailSelectionBar(selection, detailSongs, snackbar) },
    ) { padding ->
        if (inDetail) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(bottom = 88.dp),
            ) {
                if (activeDecade != null && activeDecade.years.size > 1) {
                    item(key = "year_chips") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = selectedYear == null,
                                onClick = { selectedYear = null },
                                label = { Text(stringResource(R.string.browse_all_years)) },
                            )
                            activeDecade.years.forEach { y ->
                                FilterChip(
                                    selected = selectedYear == y,
                                    onClick = { selectedYear = if (selectedYear == y) null else y },
                                    label = { Text(y.toString()) },
                                )
                            }
                        }
                    }
                }
                item(key = "actions") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilledTonalButton(
                            onClick = { detailSongs.firstOrNull()?.let { playback.playSong(it, detailSongs) } },
                            enabled = detailSongs.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.browse_play_all))
                        }
                        OutlinedButton(
                            onClick = { playback.playShuffled(detailSongs) },
                            enabled = detailSongs.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.browse_shuffle))
                        }
                    }
                }
                items(detailSongs, key = { it.id }) { song ->
                    SongRow(
                        title = song.displayTitle(),
                        artist = song.artist,
                        durationMs = song.durationMs,
                        onClick = { if (!selection.onTap(song.id)) playback.playSong(song, detailSongs) },
                        onLongClick = { if (selection.active) selection.onLongPress(song.id) else actions.show(song) },
                        onMoreClick = { actions.show(song) },
                        selected = selection.isSelected(song.id),
                        selectionActive = selection.active,
                        artwork = song.artworkPath,
                        showArtwork = true,
                        isPlaying = player.currentSong?.id == song.id,
                        swipeActions = rememberQueueSwipeActions(song, snackbar),
                    )
                }
            }
            return@Scaffold
        }

        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    label = { Text(stringResource(R.string.browse_tab_genres)) },
                )
                FilterChip(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    label = { Text(stringResource(R.string.browse_tab_decades)) },
                )
            }

            if (groups == null) return@Column // still grouping: neither a list nor "nothing here"
            if (tab == 0) {
                if (genres.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            stringResource(R.string.browse_empty_genres),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(genres, key = { it.name }) { g ->
                            BrowseGroupRow(
                                title = g.name,
                                subtitle = res.getQuantityString(R.plurals.browse_song_count, g.songs.size, g.songs.size),
                                artworkPath = g.artworkPath,
                                onClick = { selectedGenre = g.name },
                            )
                        }
                    }
                }
            } else {
                if (decades.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            stringResource(R.string.browse_empty_decades),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(decades, key = { it.decade }) { d ->
                            BrowseGroupRow(
                                title = stringResource(R.string.browse_decade_label, d.decade),
                                subtitle = res.getQuantityString(R.plurals.browse_song_count, d.songs.size, d.songs.size),
                                artworkPath = d.artworkPath,
                                onClick = { selectedDecade = d.decade; selectedYear = null },
                            )
                        }
                    }
                }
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

@Composable
private fun BrowseGroupRow(
    title: String,
    subtitle: String,
    artworkPath: String?,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AlbumArt(
                model = artworkPath,
                title = title,
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
            )
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

package de.yurtemre.sonora.ui.screens.weekly

import de.yurtemre.sonora.jam.ranNow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.library.PickReasons
import de.yurtemre.sonora.shared.library.WeeklyMixRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import kotlinx.datetime.TimeZone
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.components.SongRow
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.components.rememberQueueSwipeActions
import de.yurtemre.sonora.ui.format.countdownText
import de.yurtemre.sonora.ui.format.DateFormats
import de.yurtemre.sonora.ui.format.currentLocale
import de.yurtemre.sonora.ui.navigation.albumKeyOf
import de.yurtemre.sonora.ui.navigation.artistKeyOf
import de.yurtemre.sonora.ui.components.rememberSelectionState
import de.yurtemre.sonora.ui.screens.album.DetailSelectionBar
import de.yurtemre.sonora.ui.sheets.SongActionsHost
import de.yurtemre.sonora.ui.sheets.rememberSongActionsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import androidx.compose.runtime.saveable.rememberSaveable
import de.yurtemre.sonora.jam.JamController
import de.yurtemre.sonora.ui.navigation.Jam
import de.yurtemre.sonora.ui.screens.jam.JamStartSheet
import de.yurtemre.sonora.ui.screens.jam.jamPlayerUi
import de.yurtemre.sonora.ui.screens.jam.JamRole
import java.time.Instant

/** The weekly mix: play, shuffle, add to queue, save as playlist, and the songs with the usual actions. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WeeklyMixRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val actions = rememberSongActionsState()
    val playback: PlaybackConnection = koinInject()
    val library: LibraryRepository = koinInject()
    val repo: WeeklyMixRepository = koinInject()
    val clock: Clock = koinInject()
    val stats: StatsRepository = koinInject()
    val vm = viewModel { WeeklyMixViewModel(repo, library.songs.map { it.isNotEmpty() }, clock) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    LifecycleResumeEffect(vm) { vm.onResume(); onPauseOrDispose { } }
    val player by playback.player.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val selection = rememberSelectionState()
    LaunchedEffect(ui.songs) { if (ui.loaded) selection.keepOnly(ui.songs.map { it.id }) }
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val res = LocalResources.current
    val locale = currentLocale()
    val title = stringResource(R.string.weekly_mix_title)

    // Reasons come from local stats and are recomputed when they change (a played pick loses its "never played").
    val snapshot by stats.snapshot.collectAsStateWithLifecycle(initialValue = StatsSnapshot())
    val librarySongs by library.songs.collectAsStateWithLifecycle(initialValue = emptyList())
    val reasons by produceState(emptyMap(), ui.songs, snapshot, librarySongs) {
        value = withContext(Dispatchers.Default) {
            PickReasons.explainAll(ui.songs, librarySongs, snapshot, clock.nowMs(), TimeZone.currentSystemDefault())
        }
    }
    val reasonTexts = reasons.mapValues { (_, r) -> r.text() }

    var saving by remember { mutableStateOf(false) }
    var showJamStart by rememberSaveable { mutableStateOf(false) }
    val jamController: JamController = koinInject()
    val jamState by jamController.state.collectAsStateWithLifecycle()
    val jamUi = jamPlayerUi(jamState)
    fun save() = scope.launch {
        if (saving || ui.stale) return@launch
        saving = true
        try {
            val date = DateFormats.shortDate(Instant.ofEpochMilli(ui.weekStartMs), locale)
            val name = res.getString(R.string.weekly_mix_playlist_name, date)
            val message = if (vm.save(name) != null) res.getString(R.string.weekly_mix_saved, name)
            else res.getString(R.string.weekly_mix_save_failed)
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(message = message, duration = SnackbarDuration.Short)
        } finally { saving = false }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.nav_back)) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { if (selection.active) DetailSelectionBar(selection, ui.songs, snackbar) },
    ) { padding ->
        when {
            !ui.loaded -> Box(Modifier.fillMaxSize().padding(padding))
            ui.songs.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyState(icon = Icons.Rounded.AutoAwesome, title = title, subtitle = stringResource(R.string.weekly_mix_empty))
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                item(key = "header") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            countdownText(context, ui.countdown),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { playback.playSong(ui.songs.first(), ui.songs) }, Modifier.weight(1f)) {
                                Icon(Icons.Rounded.PlayArrow, null)
                                Text(stringResource(R.string.weekly_mix_play), Modifier.padding(start = 8.dp))
                            }
                            OutlinedButton(onClick = { playback.playShuffled(ui.songs) }, Modifier.weight(1f)) {
                                Icon(Icons.Rounded.Shuffle, null)
                                Text(stringResource(R.string.weekly_mix_shuffle), Modifier.padding(start = 8.dp))
                            }
                        }
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                if (playback.ranNow { addToQueue(ui.songs) }) scope.launch {
                                    snackbar.currentSnackbarData?.dismiss()
                                    snackbar.showSnackbar(
                                        res.getQuantityString(R.plurals.weekly_mix_added_to_queue, ui.songs.size, ui.songs.size),
                                        duration = SnackbarDuration.Short,
                                    )
                                }
                            }) {
                                Icon(Icons.AutoMirrored.Rounded.QueueMusic, null)
                                Text(stringResource(R.string.weekly_mix_add_to_queue), Modifier.padding(start = 8.dp))
                            }
                            TextButton(onClick = { save() }, enabled = !saving && !ui.stale) {
                                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null)
                                Text(stringResource(R.string.weekly_mix_save), Modifier.padding(start = 8.dp))
                            }
                            // Not while a guest in someone else's Jam: hosting would end it and bring the own queue back.
                            // While hosting, the Jam already shares whatever plays: open it instead of starting another.
                            when (jamUi.role) {
                                JamRole.None -> TextButton(onClick = { showJamStart = true }) {
                                    Icon(Icons.Rounded.Groups, null)
                                    Text(stringResource(R.string.jam_start), Modifier.padding(start = 8.dp))
                                }
                                JamRole.Host -> TextButton(onClick = { onNavigate(Jam()) }) {
                                    Icon(Icons.Rounded.Groups, null)
                                    Text(stringResource(R.string.jam_open), Modifier.padding(start = 8.dp))
                                }
                                JamRole.Guest -> Unit
                            }
                        }
                    }
                }
                items(ui.songs, key = { it.id }) { song ->
                    SongRow(
                        title = song.displayTitle(),
                        artist = song.artist,
                        durationMs = song.durationMs,
                        artwork = song.artworkPath,
                        showArtwork = true,
                        isPlaying = player.currentSong?.id == song.id,
                        selected = selection.isSelected(song.id),
                        selectionActive = selection.active,
                        onClick = { if (!selection.onTap(song.id)) playback.playSong(song, ui.songs) },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            if (selection.active) selection.onLongPress(song.id) else actions.show(song)
                        },
                        onMoreClick = { actions.show(song) },
                        swipeActions = rememberQueueSwipeActions(song, snackbar),
                        supportingText = reasonTexts[song.id],
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
    if (showJamStart) JamStartSheet(
        onDismiss = { showJamStart = false },
        onStart = { settings ->
            showJamStart = false
            // Play the mix first: the Jam shares whatever the host's player plays.
            if (ui.songs.isNotEmpty()) playback.playSong(ui.songs.first(), ui.songs)
            onNavigate(Jam.hosting(settings))
        },
    )
    SongActionsHost(
        state = actions,
        snackbarHostState = snackbar,
        onSelect = { selection.onLongPress(it.id) },
        onGoToAlbum = { onNavigate(albumKeyOf(it)) },
        onGoToArtist = { onNavigate(artistKeyOf(it)) },
        whyThis = { song -> reasonTexts[song.id] },
    )
}

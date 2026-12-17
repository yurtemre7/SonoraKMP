package de.yurtemre.sonora.ui.screens.nowplaying

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.SleepTimerUiState
import de.yurtemre.sonora.shared.model.MfxPreset
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.MfxBadge
import de.yurtemre.sonora.ui.components.SleepTimerBadge
import de.yurtemre.sonora.ui.components.Visualizer
import de.yurtemre.sonora.ui.components.WavySeekBar
import de.yurtemre.sonora.ui.components.backdrop.PlayerBackdropView
import de.yurtemre.sonora.ui.screens.nowplaying.sheets.EffectsSheet
import de.yurtemre.sonora.ui.screens.nowplaying.sheets.SleepTimerSheet
import de.yurtemre.sonora.ui.sheets.SongInfoSheet
import org.koin.compose.koinInject
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalResources
import de.yurtemre.sonora.shared.jam.MAX_JAM_QUEUE
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.flowOf
import de.yurtemre.sonora.ui.format.DurationFormat
import de.yurtemre.sonora.shared.library.notes.LinerNote
import de.yurtemre.sonora.shared.library.notes.LinerNotes
import de.yurtemre.sonora.shared.repo.api.LinerNoteRepository
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberUpdatedState
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.jam.JamController
import de.yurtemre.sonora.ui.navigation.Jam
import de.yurtemre.sonora.ui.screens.jam.JamBanner
import de.yurtemre.sonora.jam.JamGuestActions
import de.yurtemre.sonora.ui.screens.jam.JamGuestProgress
import de.yurtemre.sonora.ui.screens.jam.JamQueueView
import de.yurtemre.sonora.ui.screens.jam.JamStartSheet
import de.yurtemre.sonora.ui.screens.jam.LocalJamPlayerUi
import de.yurtemre.sonora.ui.screens.jam.joinedOrNull
import de.yurtemre.sonora.ui.screens.jam.jamPlayerUi

/**
 * Full-screen Now Playing (UI-16/17/22). Back from a non-player view returns to the player first;
 * the slot's predictive back then collapses the overlay.
 */
@Composable
fun NowPlayingOverlay(
    onCollapse: () -> Unit,
    onOpenAlbum: (Song) -> Unit,
    onOpenArtist: (Song) -> Unit,
    modifier: Modifier = Modifier,
    onMfx: (() -> Unit)? = null,
    onSleepTimer: (() -> Unit)? = null,
    seekBar: (@Composable () -> Unit)? = null,
    snackbarHostState: SnackbarHostState? = null,
    upNext: (@Composable () -> Unit)? = null,
    dragModifier: Modifier = Modifier,
    onJam: (NavKey) -> Unit = {},
    /** False when Now Playing is one pane of a wider window: the system bar icons then follow the theme, not the cover. */
    fillsWindow: Boolean = true,
) {
    val playback = koinInject<de.yurtemre.sonora.playback.api.PlaybackConnection>()
    val favorites = koinInject<de.yurtemre.sonora.shared.repo.api.FavoritesRepository>()
    val settings = koinInject<de.yurtemre.sonora.shared.settings.SettingsRepository>()
    val vm = viewModel { NowPlayingViewModel(playback, favorites, settings) }
    val state by vm.player.collectAsStateWithLifecycle()
    val queue by playback.queue.collectAsStateWithLifecycle()
    val sleepTimer by playback.sleepTimer.collectAsStateWithLifecycle()
    val ownMfx by playback.mfx.collectAsStateWithLifecycle()
    val isFavorite by vm.isFavorite.collectAsStateWithLifecycle()
    val immersive by vm.immersive.collectAsStateWithLifecycle()
    val style by vm.style.collectAsStateWithLifecycle()
    val titleStyle by vm.titleStyle.collectAsStateWithLifecycle()
    val backdrop by vm.backdrop.collectAsStateWithLifecycle()
    val showVisualizer by vm.showVisualizer.collectAsStateWithLifecycle()
    var view by rememberSaveable { mutableStateOf(NowPlayingView.Player) }
    // Lyrics over the cover, the first step of the three-tap Lyrics button.
    var lyricsOnArt by rememberSaveable { mutableStateOf(false) }
    var showEffects by rememberSaveable { mutableStateOf(false) }
    var showSleep by rememberSaveable { mutableStateOf(false) }
    var showAbLoop by rememberSaveable { mutableStateOf(false) }
    var showInfo by rememberSaveable { mutableStateOf(false) }
    var showJamStart by rememberSaveable { mutableStateOf(false) }
    // Jam: a guest's player mirrors the host, so controls that would diverge are hidden or become requests.
    val jamController = koinInject<JamController>()
    val jamState by jamController.state.collectAsStateWithLifecycle()
    val jamUi = jamPlayerUi(jamState)
    // A guest plays at the host's rate (its own EQ effects still apply): the tag shows that, not the own settings.
    val mfx = jamUi.hostRate?.let { (speed, pitch) ->
        ownMfx.copy(preset = MfxPreset.entries.first { it.isNormal }, customSpeed = speed, customPitch = pitch)
    } ?: ownMfx
    val joined by rememberUpdatedState(jamState.joinedOrNull())
    val guestActions = remember(jamController) { JamGuestActions(jamController) }
    val scope = rememberCoroutineScope()
    val res = LocalResources.current
    if (showJamStart) JamStartSheet(
        onDismiss = { showJamStart = false },
        onStart = { settings -> showJamStart = false; onJam(Jam.hosting(settings)) },
    )
    val openMfx: () -> Unit = onMfx ?: { showEffects = true }
    val openSleep: () -> Unit = onSleepTimer ?: { showSleep = true }
    // A Jam guest has no effects or sleep timer sheet (one opened before joining closes with the join).
    if (showEffects && jamUi.showMfxControls) EffectsSheet(onDismiss = { showEffects = false }, connection = playback)
    if (showSleep && jamUi.showSleepTimer) SleepTimerSheet(onDismiss = { showSleep = false }, connection = playback)
    if (showAbLoop && jamUi.showSeek && state.currentSong != null) {
        de.yurtemre.sonora.ui.screens.nowplaying.sheets.AbLoopSheet(
            loop = state.abLoop,
            durationMs = state.durationMs,
            onSetA = playback::setAbLoopA,
            onSetB = playback::setAbLoopB,
            onSetRange = playback::setAbLoopRange,
            onJumpTo = playback::seekTo,
            onClear = playback::clearAbLoop,
            onDismiss = { showAbLoop = false },
        )
    }

    // Composed after the slot's handler, so it wins while a secondary view is open.
    BackHandler(enabled = view != NowPlayingView.Player || lyricsOnArt) { view = NowPlayingView.Player; lyricsOnArt = false }

    val song = state.currentSong
    val latestOnCollapse by rememberUpdatedState(onCollapse)
    LaunchedEffect(song == null) {
        if (song == null) latestOnCollapse()
    }
    PlayerBackdropView(
        backdrop = backdrop,
        artworkPath = song?.artworkPath,
        seed = song?.seedColor?.let { Color(it) },
        modifier = modifier.fillMaxSize(),
    ) {
        // The backdrop is not a Surface, so icons would default to black in dark theme.
        val coverMetrics = remember { CoverTextMetrics() }
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
            LocalCoverTextMetrics provides coverMetrics,
        ) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        // Cover-led styles (Poster, Cinema, Magazine, Spotlight, Split tone, Polaroid) paint the cover behind the header and controls, which follow the app theme.
        // The Lyrics, Up next and Related views keep the style's own cover layer (the same one as the player) under one more veil
        // in the theme surface colour, solved so text reaches 4.5:1 over everything the layer shows; the veil fades in and out.
        val panel = view != NowPlayingView.Player
        val coverMode = if (song == null) CoverMode.None else coverMode(style, maxWidth > maxHeight)
        if (song != null && coverMode != CoverMode.None) CoverLayer(song, coverMode, isPlaying = state.isPlaying)
        // Both are always composed and remembered (a switch must not restart a solve or lose the measured title position); one is picked.
        val playerScrims = rememberCoverScrims(song, coverMode, maxWidth.value, maxHeight.value)
        val panelScrims = rememberPanelScrims(song, coverMode, maxWidth.value, maxHeight.value)
        val scrims = if (panel) panelScrims else playerScrims
        val reduceMotion = de.yurtemre.sonora.ui.theme.LocalReduceMotion.current
        // The veil is a State read only while drawing, so its 450 ms fade does not recompose the overlay.
        val veil = androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (panel && coverMode != CoverMode.None) scrims.bottomPeak else 0f,
            animationSpec = if (reduceMotion) androidx.compose.animation.core.snap()
            else androidx.compose.animation.core.tween(de.yurtemre.sonora.ui.theme.ColorTransitionMillis, easing = de.yurtemre.sonora.ui.theme.EmphasizedEasing),
            label = "panelVeil",
        )
        val veilColor = androidx.compose.material3.MaterialTheme.colorScheme.surface
        Box(Modifier.fillMaxSize().drawBehind { drawRect(veilColor.copy(alpha = veil.value)) })
        CoverSystemBars(fillsWindow && coverMode != CoverMode.None, scrims.darkStatusIcons, scrims.darkNavIcons)
        OnCoverTheme(coverMode != CoverMode.None, scrims) {
        Column(Modifier.fillMaxSize().then(dragModifier).safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onCollapse) {
                    Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.np_collapse))
                }
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    MfxBadge(mfx, onClick = if (jamUi.showMfxControls) openMfx else null)
                    if (jamUi.showSleepTimer) SleepTimerBadge(sleepTimer, onClick = openSleep)
                    if (jamUi.showSeek) {
                        de.yurtemre.sonora.ui.screens.nowplaying.sheets.AbLoopBadge(
                            loop = state.abLoop,
                            onClick = { showAbLoop = true },
                        )
                    }
                }
                NowPlayingMenu(
                    jamUi,
                    hasSong = song != null,
                    onSongInfo = { showInfo = true },
                    onDrivingMode = { onJam(de.yurtemre.sonora.ui.navigation.DrivingMode) },
                    onAbLoop = { showAbLoop = true },
                    onJamStart = { showJamStart = true },
                    onJamJoin = { onJam(Jam(join = true)) },
                    onJamOpen = { onJam(Jam()) },
                    onJamLeave = jamController::leave,
                )
            }
            JamBanner(
                jamUi,
                onOpen = { onJam(Jam()) },
                onLeave = jamController::leave,
                onDismissEnded = jamController::dismiss,
            )
            RecordBanner(isPlaying = state.isPlaying)
            if (song == null) return@Column
            if (showInfo) AppThemedPopup { SongInfoSheet(song, onDismiss = { showInfo = false }) }
            val actions = remember(vm, onOpenAlbum, onOpenArtist, openMfx, openSleep, guestActions) { PlayerActions(
                onTogglePlayPause = { joined?.let(guestActions::playPause) ?: vm.togglePlayPause() },
                onPrevious = { joined?.let(guestActions::previous) ?: vm.previous() },
                onNext = { joined?.let(guestActions::next) ?: vm.next() },
                onToggleShuffle = vm::toggleShuffle,
                onCycleRepeat = vm::cycleRepeat,
                onToggleFavorite = vm::toggleFavorite,
                onToggleImmersive = vm::toggleImmersive,
                onOpenAlbum = onOpenAlbum,
                onOpenArtist = onOpenArtist,
                onMfx = openMfx,
                onSleepTimer = openSleep,
            ) }
            CompositionLocalProvider(LocalJamPlayerUi provides jamUi) {
            val guest = joined
            // Back from a panel view the player pane fades in (a panel's own fade is in StylePanelView); none with reduce motion.
            val prevView = remember { arrayOf(view) }
            val fromPanel = prevView[0] != NowPlayingView.Player
            val playerFade = remember(view) {
                androidx.compose.animation.core.Animatable(if (view == NowPlayingView.Player && fromPanel && !reduceMotion) 0f else 1f)
            }
            androidx.compose.runtime.SideEffect { prevView[0] = view }
            LaunchedEffect(playerFade) {
                if (playerFade.value < 1f) playerFade.animateTo(1f, androidx.compose.animation.core.tween(250))
            }
            PlayerView(
                modifier = Modifier.graphicsLayer { alpha = playerFade.value },
                song = song,
                state = state,
                isFavorite = isFavorite,
                immersive = immersive,
                view = view,
                onViewChange = { target ->
                    when {
                        // Lyrics: 1st tap = over the cover, 2nd = the full view, 3rd (target Player) = back to the cover.
                        // The Minimalist style has no cover, so it goes straight to the full view.
                        target == NowPlayingView.Lyrics && view == NowPlayingView.Player && style != NowPlayingStyle.Minimalist ->
                            if (lyricsOnArt) { lyricsOnArt = false; view = NowPlayingView.Lyrics } else lyricsOnArt = true
                        else -> { lyricsOnArt = false; view = target }
                    }
                },
                lyricsOnArt = lyricsOnArt,
                artLyrics = {
                    val position = vm.positionMs.collectAsStateWithLifecycle(0L)
                    ArtLyricsOverlay(song, { position.value })
                },
                actions = actions,
                queue = if (guest != null) null else queue,
                onSkipTo = { if (guest == null) vm.skipTo(it) },
                style = style,
                titleStyle = titleStyle,
                visualizer = if (showVisualizer) {
                    { Visualizer(state.isPlaying, Modifier.padding(bottom = 8.dp), live = true) }
                } else null,
                elapsed = { LiveElapsed(vm, state.durationMs) },
                sleepTimerActive = sleepTimer !is SleepTimerUiState.Inactive,
                mfxActive = mfx.isActive,
                seekBar = {
                    when {
                        !jamUi.showSeek -> LiveGuestProgress(vm, state.durationMs)
                        seekBar != null -> seekBar()
                        else -> LiveSeekBar(vm, state.durationMs, state.isPlaying)
                    }
                },
                upNext = {
                    if (guest != null) JamQueueView(
                        guest,
                        onAdd = { s ->
                            val sent = joined?.let { guestActions.add(it, listOf(s)) } ?: return@JamQueueView
                            val message = if (sent > 0) res.getString(R.string.jam_add_sent, s.title)
                            else res.getString(R.string.jam_queue_full, MAX_JAM_QUEUE)
                            if (snackbarHostState != null) scope.launch {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                snackbarHostState.showSnackbar(message)
                            }
                        },
                        onFetch = { jamSong -> jamController.requestFetch(jamSong) },
                    )
                    else if (upNext != null) upNext()
                    else UpNextView(snackbarHostState ?: remember { SnackbarHostState() }, connection = playback)
                },
                lyrics = {
                    val positionState = vm.positionMs.collectAsStateWithLifecycle(0L)
                    LyricsView(
                        song, { positionState.value }, { if (guest == null) vm.seekTo(it) }, Modifier.fillMaxSize(),
                        onOpenOnlineSettings = { onJam(de.yurtemre.sonora.ui.navigation.SettingsOnline) }, // onJam = shell navigate
                        snackbarHostState = snackbarHostState,
                    )
                },
                related = {
                    RelatedView(
                        song = song,
                        onPlay = { s, list -> playback.playSong(s, list) },
                        onOpenAlbum = { onOpenAlbum(song) },
                        onOpenArtist = { onOpenArtist(song) },
                        modifier = Modifier.fillMaxSize(),
                    )
                },
            )
            }
        }
        }
        }
        }
    }
}

/** Wavy seek bar fed by the live 200 ms position ticker (PLAY-25). */
@Composable
private fun LiveSeekBar(vm: NowPlayingViewModel, durationMs: Long, isPlaying: Boolean) {
    val position by vm.positionMs.collectAsStateWithLifecycle(0L)
    val duration = maxOf(durationMs, position)
    // Liner notes (D-94): private ticks at the note positions; the player's positions are clip-relative.
    val notesRepo = koinInject<LinerNoteRepository>()
    val player by vm.player.collectAsStateWithLifecycle()
    val songId = player.currentSong?.id
    val notes by remember(songId) {
        if (songId == null || songId < 0) flowOf(emptyList<LinerNote>()) else notesRepo.notes(songId)
    }.collectAsStateWithLifecycle(emptyList())
    val clipStart = player.clipStartMs.coerceAtLeast(0L)
    val ticks = remember(notes, duration, clipStart) { LinerNotes.ticks(notes, clipStart + duration, clipStart) }
    var shown by remember(songId) { mutableStateOf<LinerNote?>(null) }
    WavySeekBar(
        positionMs = position,
        durationMs = duration,
        isPlaying = isPlaying,
        onSeek = vm::seekTo,
        modifier = Modifier.fillMaxWidth(),
        markers = ticks,
        onMarkerClick = { id -> shown = notes.firstOrNull { it.id == id } },
        loopRange = player.abLoop?.fractionRange(duration),
    )
    shown?.let { note ->
        val time = DurationFormat.clockMs(note.positionMs)
        AppThemedPopup { AlertDialog(
            onDismissRequest = { shown = null },
            title = { Text(stringResource(R.string.notes_tick_title, time)) },
            text = { Text(note.text) },
            confirmButton = {
                TextButton(onClick = { vm.seekTo(LinerNotes.clipRelativeMs(note.positionMs, clipStart).coerceAtLeast(0L)); shown = null }) {
                    Text(stringResource(R.string.notes_jump))
                }
            },
            dismissButton = { TextButton(onClick = { shown = null }) { Text(stringResource(R.string.notes_close)) } },
        ) }
    }
}

/** A Jam guest's position without seeking. */
@Composable
private fun LiveGuestProgress(vm: NowPlayingViewModel, durationMs: Long) {
    val position by vm.positionMs.collectAsStateWithLifecycle(0L)
    JamGuestProgress(position, maxOf(durationMs, position))
}

/** Large tabular elapsed / total time for the minimalist style. */
@Composable
private fun LiveElapsed(vm: NowPlayingViewModel, durationMs: Long) {
    val position by vm.positionMs.collectAsStateWithLifecycle(0L)
    MinimalTime(position, maxOf(durationMs, position))
}

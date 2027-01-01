package de.yurtemre.sonora.ui.screens.nowplaying

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import de.yurtemre.sonora.playback.api.PlayerUiState
import de.yurtemre.sonora.playback.api.SleepTimerUiState
import de.yurtemre.sonora.shared.model.DropTiming
import de.yurtemre.sonora.shared.model.MfxPreset
import de.yurtemre.sonora.shared.model.PlayerBackdrop
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.DialogAction
import de.yurtemre.sonora.ui.components.SonoraDialog
import de.yurtemre.sonora.ui.navigation.SamePlace
import de.yurtemre.sonora.ui.navigation.KeptWhileHidden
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
import de.yurtemre.sonora.loudness.PlayingSongAnalysis
import de.yurtemre.sonora.shared.library.PodcastRule
import de.yurtemre.sonora.shared.repo.api.PodcastRepository
import de.yurtemre.sonora.shared.repo.api.SongShapeRepository
import de.yurtemre.sonora.ui.screens.nowplaying.sheets.PlayingMomentsSheet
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
    /** True while something covers all of it: nothing is composed (no animations, no bar icons), what was open is kept. */
    hidden: Boolean = false,
) = SamePlace { KeptWhileHidden(hidden) { // full screen or a pane: an open view, menu or tag editor stays open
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
    val backdrop by vm.backdrop.collectAsStateWithLifecycle()
    val moveWithMusic by vm.moveWithMusic.collectAsStateWithLifecycle()
    val showVisualizer by vm.showVisualizer.collectAsStateWithLifecycle()
    var view by rememberSaveable { mutableStateOf(NowPlayingView.Player) }
    // Lyrics over the cover, the middle state of the Lyrics button (LyricsButtonState.OnCover).
    var lyricsOnArt by rememberSaveable { mutableStateOf(false) }
    var showEffects by rememberSaveable { mutableStateOf(false) }
    var showSleep by rememberSaveable { mutableStateOf(false) }
    var showAbLoop by rememberSaveable { mutableStateOf(false) }
    var showInfo by rememberSaveable { mutableStateOf(false) }
    var showMoments by remember(state.currentSong?.id) { mutableStateOf(false) }
    val podcasts by koinInject<PodcastRepository>().rule.collectAsStateWithLifecycle(PodcastRule())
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
    val messages = snackbarHostState ?: remember { SnackbarHostState() }
    if (showJamStart) JamStartSheet(
        onDismiss = { showJamStart = false },
        onStart = { settings -> showJamStart = false; onJam(Jam.hosting(settings)) },
    )
    val openMfx: () -> Unit = onMfx ?: { showEffects = true }
    val openSleep: () -> Unit = onSleepTimer ?: { showSleep = true }
    // A Jam guest has no effects or sleep timer sheet (one opened before joining closes with the join).
    if (showEffects && jamUi.showMfxControls) EffectsSheet(onDismiss = { showEffects = false }, connection = playback)
    if (showSleep && jamUi.showSleepTimer) SleepTimerSheet(onDismiss = { showSleep = false }, connection = playback)
    if (showMoments && jamUi.showSeek) PlayingMomentsSheet(vm, onDismiss = { showMoments = false })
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

    // Lyrics over the cover belongs to the style it was opened in: a style change drops it.
    val lastStyle = remember { arrayOf(style) }
    androidx.compose.runtime.SideEffect {
        if (lastStyle[0] != style) {
            lastStyle[0] = style
            lyricsOnArt = false
        }
    }

    // Composed after the slot's handler, so it wins while a secondary view is open.
    BackHandler(enabled = view != NowPlayingView.Player || lyricsOnArt) { view = NowPlayingView.Player; lyricsOnArt = false }

    val song = state.currentSong
    val latestOnCollapse by rememberUpdatedState(onCollapse)
    LaunchedEffect(song == null) {
        if (song == null) latestOnCollapse()
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize()) {
    // Cover-led styles (Poster, Cinema, Magazine, Spotlight, Split tone, Polaroid) paint the cover behind the header and controls, which follow the app theme.
    val coverMode = if (song == null) CoverMode.None else coverMode(style, maxWidth > maxHeight)
    val widthDp = maxWidth.value
    val heightDp = maxHeight.value
    PlayerBackdropView(
        // An opaque cover layer hides the backdrop: the plain one costs nothing there.
        backdrop = if (coverMode == CoverMode.None) backdrop else PlayerBackdrop.Tint,
        artworkPath = song?.artworkPath,
        seed = song?.seedColor?.let { Color(it) },
        modifier = Modifier.fillMaxSize(),
        animate = state.isPlaying,
    ) {
        // The backdrop is not a Surface, so icons would default to black in dark theme.
        val coverMetrics = remember { CoverTextMetrics() }
        val motion = if (moveWithMusic && song != null) remember { MusicMotion() } else null
        androidx.compose.runtime.CompositionLocalProvider(
            LocalMusicMotion provides motion,
            androidx.compose.material3.LocalContentColor provides androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
            LocalCoverTextMetrics provides coverMetrics,
        ) {
        // The Lyrics, Up next and Related views keep the style's own cover layer (the same one as the player) under one more veil
        // in the theme surface colour, solved so text reaches 4.5:1 over everything the layer shows; the veil fades in and out.
        val panel = view != NowPlayingView.Player
        if (song != null && coverMode != CoverMode.None) CoverLayer(song, coverMode, isPlaying = state.isPlaying)
        // Both are always composed and remembered (a switch must not restart a solve or lose the measured title position); one is picked.
        val playerScrims = rememberCoverScrims(song, coverMode, widthDp, heightDp)
        // The panel's controls stand where the player's do, on the same cover layer plus the veil: the accent is judged there (D-119).
        val panelScrims = rememberPanelScrims(song, coverMode, widthDp, heightDp, playerScrims.layerUnder)
        val scrims = if (panel) panelScrims else playerScrims
        if (motion != null && song != null) {
            // Lyrics and lists are there to be read: nothing moves around them. A voice has bass too, but no beat.
            NowPlayingMotion(motion, vm, song, state, mfx.effectiveSpeed, active = state.isPlaying && !panel && !lyricsOnArt && !podcasts.isPodcast(song))
            val cs = baseColorScheme()
            val band = if (coverMode == CoverMode.None || coverMode == CoverMode.Polaroid) null else playerScrims.motionBand(landscape = widthDp > heightDp)
            // On a picture white and the accent together: one of them stands out on any cover.
            if (band == null) MusicMotionLayer(motion, cs.primary, cs.tertiary, band)
            else MusicMotionLayer(motion, Color.White, cs.primary, band)
        }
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
                    onMoments = song?.takeUnless(podcasts::isPodcast)?.let { { showMoments = true } }, // moments are about music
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
            // The fades between the player and a panel are PlayerView's and touch only the content above the controls (D-119).
            PlayerView(
                song = song,
                state = state,
                isFavorite = isFavorite,
                immersive = immersive,
                view = view,
                onViewChange = { target -> lyricsOnArt = false; view = target },
                lyricsOnArt = lyricsOnArt,
                // The Lyrics button's three states (D-120): off, over the cover, the full view (Minimalist: off, full).
                onLyricsChange = { lyrics -> lyricsOnArt = lyrics.onCover; view = lyrics.view },
                artLyrics = {
                    val position = vm.positionMs.collectAsStateWithLifecycle()
                    ArtLyricsOverlay(song, { position.value })
                },
                actions = actions,
                queue = if (guest != null) null else queue,
                onSkipTo = { if (guest == null) vm.skipTo(it) },
                style = style,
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
                    else UpNextView(messages, onOpenAlbum = onOpenAlbum, onOpenArtist = onOpenArtist, connection = playback)
                },
                lyrics = {
                    val positionState = vm.positionMs.collectAsStateWithLifecycle()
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
                        onOpenAlbum = onOpenAlbum,
                        onOpenArtist = onOpenArtist,
                        snackbarHostState = messages,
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
} }

/** The drops of [song] as the user corrected them (D-167), for [motion]. */
@Composable
private fun NowPlayingMotion(motion: MusicMotion, vm: NowPlayingViewModel, song: Song, player: PlayerUiState, speed: Float, active: Boolean) {
    val shapes = koinInject<SongShapeRepository>()
    val shape by remember(song.id, song.filePath, song.fileSize, song.lastModifiedMs) { shapes.shape(song) }.collectAsStateWithLifecycle(null)
    val timing = remember(shape, player.durationMs, player.clipStartMs) {
        DropTiming(shape?.momentsIn(player.clipStartMs, player.durationMs).orEmpty())
    }
    MusicMotionEffect(motion, active, timing, speed, vm::currentPositionMs)
}

/** The free part of a cover that fills the screen: between the header and where the text starts. */
private fun CoverScrims.motionBand(landscape: Boolean): MotionBand = when {
    !landscape -> MotionBand(headerHold, textHold, vertical = true, outside = 0f)
    textAtStart -> MotionBand(textHold, 1f, vertical = false, outside = 0f)
    else -> MotionBand(0f, textHold, vertical = false, outside = 0f)
}

/** Wavy seek bar fed by the live 200 ms position ticker (PLAY-25). */
@Composable
private fun LiveSeekBar(vm: NowPlayingViewModel, durationMs: Long, isPlaying: Boolean) {
    val position by vm.positionMs.collectAsStateWithLifecycle()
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
    // Moments and waveform from the background analysis (D-167).
    val shapes = koinInject<SongShapeRepository>()
    val song = player.currentSong
    val shape by remember(songId, song?.filePath, song?.fileSize, song?.lastModifiedMs) {
        if (song == null) flowOf(null) else shapes.shape(song)
    }.collectAsStateWithLifecycle(null)
    val analysis = koinInject<PlayingSongAnalysis>()
    LaunchedEffect(songId, song?.filePath, song?.lastModifiedMs) { if (song != null) analysis.analyse(song) }
    val moments = remember(shape, duration, clipStart) { shape?.momentsIn(clipStart, duration).orEmpty() }
    val waveform = remember(shape, duration, clipStart) {
        shape?.takeIf { it.points > 0 }?.let { s -> { bars: Int -> s.waveform(clipStart, duration, bars) } }
    }
    var showMoments by remember(songId) { mutableStateOf(false) }
    WavySeekBar(
        positionMs = position,
        durationMs = duration,
        isPlaying = isPlaying,
        onSeek = vm::seekTo,
        modifier = Modifier.fillMaxWidth(),
        markers = ticks,
        onMarkerClick = { id -> shown = notes.firstOrNull { it.id == id } },
        loopRange = player.abLoop?.fractionRange(duration),
        moments = moments,
        onMoments = { showMoments = true },
        waveform = waveform,
    )
    if (showMoments) AppThemedPopup { PlayingMomentsSheet(vm, onDismiss = { showMoments = false }) }
    shown?.let { note ->
        val time = DurationFormat.clockMs(note.positionMs)
        AppThemedPopup { SonoraDialog(
            onDismissRequest = { shown = null },
            title = { Text(stringResource(R.string.notes_tick_title, time)) },
            text = { Text(note.text) },
            confirm = DialogAction(stringResource(R.string.notes_jump)) {
                vm.seekTo(LinerNotes.clipRelativeMs(note.positionMs, clipStart).coerceAtLeast(0L)); shown = null
            },
            dismiss = DialogAction(stringResource(R.string.notes_close)) { shown = null },
        ) }
    }
}

/** A Jam guest's position without seeking. */
@Composable
private fun LiveGuestProgress(vm: NowPlayingViewModel, durationMs: Long) {
    val position by vm.positionMs.collectAsStateWithLifecycle()
    JamGuestProgress(position, maxOf(durationMs, position))
}

/** Large tabular elapsed / total time for the minimalist style. */
@Composable
private fun LiveElapsed(vm: NowPlayingViewModel, durationMs: Long) {
    val position by vm.positionMs.collectAsStateWithLifecycle()
    MinimalTime(position, maxOf(durationMs, position))
}

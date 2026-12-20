package de.yurtemre.sonora.ui.screens.nowplaying

import de.yurtemre.sonora.ui.components.displayAlbum
import de.yurtemre.sonora.ui.components.displayArtist
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.clip
import de.yurtemre.sonora.ui.theme.SleeveShape
import de.yurtemre.sonora.ui.components.displayTitle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.graphicsLayer
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlayerUiState
import de.yurtemre.sonora.playback.api.QueueUiState
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.shared.model.RepeatMode
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.TitleStyle
import de.yurtemre.sonora.shared.model.NowPlayingAction
import de.yurtemre.sonora.ui.components.LocalDisplayPrefs
import de.yurtemre.sonora.ui.components.OutputSwitcher
import de.yurtemre.sonora.ui.components.PulseButton
import de.yurtemre.sonora.ui.screens.jam.LocalJamPlayerUi

/** Which pane the overlay shows (UI-17). */
enum class NowPlayingView { Player, UpNext, Lyrics, Related }

/** Callbacks for the player view; MFX and sleep timer open sheets later. */
class PlayerActions(
    val onTogglePlayPause: () -> Unit,
    val onPrevious: () -> Unit,
    val onNext: () -> Unit,
    val onToggleShuffle: () -> Unit,
    val onCycleRepeat: () -> Unit,
    val onToggleFavorite: () -> Unit,
    val onToggleImmersive: () -> Unit,
    val onOpenAlbum: (Song) -> Unit,
    val onOpenArtist: (Song) -> Unit,
    val onMfx: () -> Unit,
    val onSleepTimer: () -> Unit,
)

/** Modern layout (UI-16): Spine | sleeve + chips, seek bar, transport, secondary row, view switcher. */
@Composable
fun PlayerView(
    song: Song,
    state: PlayerUiState,
    isFavorite: Boolean,
    immersive: Boolean,
    view: NowPlayingView,
    onViewChange: (NowPlayingView) -> Unit,
    actions: PlayerActions,
    seekBar: @Composable () -> Unit,
    upNext: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    lyrics: @Composable () -> Unit = {},
    related: @Composable () -> Unit = {},
    queue: QueueUiState? = null,
    onSkipTo: (Long) -> Unit = {},
    style: NowPlayingStyle = NowPlayingStyle.Modern,
    titleStyle: TitleStyle = TitleStyle.Hybrid,
    visualizer: (@Composable () -> Unit)? = null,
    elapsed: @Composable () -> Unit = {},
    sleepTimerActive: Boolean = false,
    mfxActive: Boolean = false,
    lyricsOnArt: Boolean = false,
    artLyrics: @Composable () -> Unit = {},
) {
    // Always wrapped in the same Box, so toggling the lyrics overlay never recreates the cover (and its pager).
    val art: @Composable (Modifier) -> Unit = { m ->
        Box(m) {
            val fill = Modifier.fillMaxSize()
            if (style == NowPlayingStyle.Vinyl) VinylArtwork(song, state.isPlaying, immersive, actions.onToggleImmersive, fill, queue, onSkipTo)
            else ArtworkArea(song, immersive, actions.onToggleImmersive, fill, queue, onSkipTo)
            if (lyricsOnArt) {
                // Vinyl: only over the sleeve, the record beside it stays visible.
                val over = if (style == NowPlayingStyle.Vinyl) {
                    Modifier.align(Alignment.CenterStart).fillMaxHeight(VINYL_SLEEVE).aspectRatio(1f)
                } else Modifier.matchParentSize()
                Box(over.clip(SleeveShape)) { artLyrics() }
            }
        }
    }
    // The controls (seek bar, transport, secondary row, view switcher) are one movable composition shared by every
    // layout below, so switching between the player and a panel, or portrait and landscape, moves them instead of
    // recreating them: no reset seek bar, no re-run toggle animations, no fade (D-119). Only one layout calls it at a time.
    val movableControls = remember { movableContentOf { a: ControlsArgs -> ControlsStack(a) } }
    // Minimalist has no lyrics over a cover, so Lyrics is never shown checked there (a leftover from another style).
    val args = ControlsArgs(
        state, isFavorite, actions, sleepTimerActive, mfxActive, view, onViewChange,
        lyricsOnArt && style != NowPlayingStyle.Minimalist, seekBar, visualizer,
    )
    val controls: ControlsSlot = { extras, animate -> movableControls(args.copy(extras = extras, animateExtras = animate)) }
    // Spotlight's secondary row and view switcher: shown on the way back from a panel (the switcher was just used), hidden again by its own timer.
    val spotlightExtras = rememberSaveable(style) { mutableStateOf(false) }
    CompositionLocalProvider(LocalPaneContentAlpha provides rememberPaneContentFade(view)) {
    // One BoxWithConstraints for every layout, so the controls always move inside the same composition.
    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        when {
            // The Lyrics, Up next and Related panels keep the chosen style: cover-led ones over their cover, Minimalist with its own header.
            // Portrait Gallery has no full-bleed cover, so its panels keep the normal backdrop.
            style.hasOwnPanelLayout && view != NowPlayingView.Player -> {
                if (style == NowPlayingStyle.Spotlight) SideEffect { spotlightExtras.value = true }
                StylePanelView(
                    style, song, immersive, view, titleStyle, landscape, controls,
                    panel = {
                        when (view) {
                            NowPlayingView.UpNext -> upNext()
                            NowPlayingView.Lyrics -> lyrics()
                            NowPlayingView.Related -> related()
                            NowPlayingView.Player -> Unit
                        }
                    },
                )
            }
            style.isCoverLed -> CoverPlayer(
                style, song, immersive, actions, landscape, controls,
                lyricsOnArt, artLyrics, queue, onSkipTo, spotlightExtras,
            )
            style == NowPlayingStyle.Minimalist ->
                MinimalPlayer(song, immersive, actions, elapsed, compact = maxHeight < MinimalCompactHeight, controls = controls, titleStyle = titleStyle)
            else -> ModernPlayer(
                song, immersive, view, actions, titleStyle, landscape, art, controls,
                upNext, lyrics, related,
            )
        }
    }
    }
}

/** What [ControlsStack] shows; every layout passes the same values, only [extras] and [animateExtras] differ. */
internal data class ControlsArgs(
    val state: PlayerUiState,
    val isFavorite: Boolean,
    val actions: PlayerActions,
    val sleepTimerActive: Boolean,
    val mfxActive: Boolean,
    val view: NowPlayingView,
    val onViewChange: (NowPlayingView) -> Unit,
    val lyricsOnArt: Boolean,
    val seekBar: @Composable () -> Unit,
    val visualizer: (@Composable () -> Unit)?,
    /** Whether the secondary row and the view switcher show. */
    val extras: Boolean = true,
    /** Whether they fade and slide in and out (Spotlight's tap) or simply appear (immersive). */
    val animateExtras: Boolean = false,
)

/** The shared control stack, called by a layout as `controls(extras, animateExtras)`; see [PlayerView]. */
internal typealias ControlsSlot = @Composable (extras: Boolean, animateExtras: Boolean) -> Unit

/**
 * Visualizer, seek bar, transport and (with [ControlsArgs.extras]) the secondary row and the view switcher. The extras
 * are always inside one AnimatedVisibility, so hiding them (immersive, Spotlight) never changes this composition's shape.
 */
@Composable
internal fun ControlsStack(a: ControlsArgs) {
    a.visualizer?.invoke()
    a.seekBar()
    Transport(a.state, a.actions)
    AnimatedVisibility(
        a.extras,
        enter = if (a.animateExtras) fadeIn() + expandVertically() else EnterTransition.None,
        exit = if (a.animateExtras) fadeOut() + shrinkVertically() else ExitTransition.None,
    ) {
        Column {
            SecondaryRow(a.state, a.isFavorite, a.actions, a.sleepTimerActive, a.mfxActive)
            ViewSwitcher(a.view, a.onViewChange, a.lyricsOnArt)
        }
    }
}

/**
 * The alpha of a pane's own content (cover foreground, title, headline; never the controls): it fades in from 0 over
 * 250 ms when the player comes back from a panel (none with reduce motion), else it is 1. Read only while drawing.
 */
internal val LocalPaneContentAlpha = staticCompositionLocalOf<() -> Float> { { 1f } }

/** Draws this element at [alpha] (a pane's [LocalPaneContentAlpha]). */
internal fun Modifier.paneFade(alpha: () -> Float): Modifier = graphicsLayer { this.alpha = alpha() }

private const val CONTENT_FADE_MILLIS = 250

@Composable
private fun rememberPaneContentFade(view: NowPlayingView): () -> Float {
    val reduce = LocalReduceMotion.current
    val previous = remember { arrayOf(view) }
    val fromPanel = previous[0] != NowPlayingView.Player
    val fade = remember(view) { Animatable(if (view == NowPlayingView.Player && fromPanel && !reduce) 0f else 1f) }
    SideEffect { previous[0] = view }
    LaunchedEffect(fade) {
        if (fade.value < 1f) fade.animateTo(1f, tween(CONTENT_FADE_MILLIS))
    }
    return remember(fade) { { fade.value } }
}

/** Modern and Vinyl: Spine | sleeve + chips over the controls (the panels replace the sleeve block). */
@Composable
private fun ModernPlayer(
    song: Song,
    immersive: Boolean,
    view: NowPlayingView,
    actions: PlayerActions,
    titleStyle: TitleStyle,
    landscape: Boolean,
    art: @Composable (Modifier) -> Unit,
    controls: ControlsSlot,
    upNext: @Composable () -> Unit,
    lyrics: @Composable () -> Unit,
    related: @Composable () -> Unit,
) {
    val ts = titleStyle.resolved()
    val spineFits = rememberSpineFits(song.displayTitle())
    val horizontalSpine = spineIsHorizontal(LocalDensity.current.fontScale)
    val fade = LocalPaneContentAlpha.current
    if (landscape && view == NowPlayingView.Player) {
        // Landscape: the sleeve takes the full safe height on the left, controls on the right, so nothing overflows
        // the safe area (the portrait column would push the square sleeve past the bottom edge).
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.fillMaxHeight().paneFade(fade)) {
                if (ts.usesSpine) {
                    Spine(song.displayTitle(), Modifier.fillMaxHeight().widthIn(max = ts.spineWidth), style = ts)
                    Spacer(Modifier.width(8.dp))
                }
                art(Modifier.fillMaxHeight().padding(bottom = 16.dp).aspectRatio(1f, matchHeightConstraintsFirst = true))
            }
            Spacer(Modifier.width(24.dp))
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center,
            ) {
                Column(Modifier.paneFade(fade)) {
                    // The plain title style has no Spine: the title leads the controls instead.
                    if (!ts.usesSpine) Spine(song.displayTitle(), Modifier.padding(bottom = 8.dp), horizontal = true, style = ts)
                    if (!immersive) MetaChips(song, actions, horizontal = true)
                }
                controls(!immersive, false)
                Spacer(Modifier.height(16.dp))
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        if (view != NowPlayingView.Player) {
            Column(Modifier.weight(1f).fillMaxWidth()) {
                when (view) {
                    NowPlayingView.UpNext -> upNext()
                    NowPlayingView.Lyrics -> lyrics()
                    NowPlayingView.Related -> related()
                    NowPlayingView.Player -> Unit
                }
            }
        } else if (horizontalSpine || !ts.usesSpine) {
            // Large fonts put the title above the sleeve; the plain title style puts it under it, like a classic player.
            val titleBelow = !ts.usesSpine && !horizontalSpine
            // Classic: cover, title and chips are one centred block, in the middle of the space between the top and
            // the controls (it used to hug the left edge and the top when the cover was narrower than the screen).
            Column(
                Modifier.weight(1f).fillMaxWidth().paneFade(fade),
                verticalArrangement = if (titleBelow) Arrangement.spacedBy(12.dp, Alignment.CenterVertically) else Arrangement.spacedBy(12.dp),
                horizontalAlignment = if (titleBelow) Alignment.CenterHorizontally else Alignment.Start,
            ) {
                if (!titleBelow) Spine(song.displayTitle(), horizontal = true, style = ts)
                // Square, but never taller than the slot left after Spine + chips, so it can't overlap them.
                art(Modifier.weight(1f, fill = false).aspectRatio(1f, matchHeightConstraintsFirst = true))
                if (titleBelow) Spine(song.displayTitle(), Modifier.fillMaxWidth(), horizontal = true, style = ts, centered = true)
                if (!immersive) MetaChips(song, actions)
            }
        } else {
            // Spine runs alongside the sleeve from the same top edge; the sleeve takes the width left by the spine
            // (capped by the slot height minus the chips). Spare height goes mostly above the block so the cover and chips
            // sit near the controls on tall panes instead of floating mid-pane.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().paneFade(fade)) {
                val spineSlot = ts.spineWidth + 8.dp
                val chips = if (immersive) 0.dp else 124.dp
                val plainSide = minOf(maxWidth - spineSlot, maxHeight - chips).coerceAtLeast(0.dp)
                // Hybrid: a title that does not fit the Spine also shows in full under the cover. Decided here, before
                // layout, so the cover is sized once and nothing jumps when the caption appears.
                val caption = ts == TitleStyle.Hybrid && !immersive && !spineFits(plainSide)
                val artSide = if (caption) minOf(maxWidth - spineSlot, maxHeight - chips - CAPTION_HEIGHT).coerceAtLeast(0.dp) else plainSide
                Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.weight(1f))
                    Row(Modifier.fillMaxWidth().height(artSide)) {
                        Spine(song.displayTitle(), Modifier.fillMaxHeight().widthIn(max = ts.spineWidth), style = ts)
                        Spacer(Modifier.width(8.dp))
                        art(Modifier.size(artSide))
                    }
                    if (!immersive) {
                        Spacer(Modifier.height(12.dp))
                        Row {
                            Spacer(Modifier.width(spineSlot))
                            Column {
                                if (caption) {
                                    Text(
                                        song.displayTitle(),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(bottom = 8.dp),
                                    )
                                }
                                MetaChips(song, actions)
                            }
                        }
                    }
                    Spacer(Modifier.weight(0.3f))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        controls(!immersive, false)
        Spacer(Modifier.height(16.dp))
    }
}

/** Room the Hybrid caption (two lines of titleMedium plus spacing) takes under the cover. */
private val CAPTION_HEIGHT = 56.dp

@Composable
private fun MetaChips(song: Song, actions: PlayerActions, horizontal: Boolean = false) {
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    val container: @Composable (@Composable () -> Unit) -> Unit = { content ->
        if (horizontal) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
    container {
        val artistLabel = stringResource(R.string.np_open_artist, displayArtist(song.artist))
        AssistChip(
            onClick = { actions.onOpenArtist(song) },
            label = { Text(displayArtist(song.artist), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Filled.Person, null) },
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = artistLabel },
        )
        val albumLabel = stringResource(R.string.np_open_album, displayAlbum(song.album))
        AssistChip(
            onClick = { actions.onOpenAlbum(song) },
            label = { Text(displayAlbum(song.album), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Filled.Album, null) },
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = albumLabel },
        )
    }
}

@Composable
internal fun Transport(state: PlayerUiState, actions: PlayerActions) {
    // In a Jam a guest's actions are requests to the host, shown only when the host allows them.
    val jam = LocalJamPlayerUi.current
    if (jam.isGuest && !jam.showSkip && !jam.showPlayPause) {
        Text(
            stringResource(R.string.jam_guest_controls_host_only),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
        )
        return
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (jam.showSkip) {
            IconButton(onClick = actions.onPrevious, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Filled.SkipPrevious, stringResource(R.string.np_previous), Modifier.size(32.dp))
            }
        }
        if (jam.showPlayPause) {
            PulseButton(isPlaying = state.isPlaying, onClick = actions.onTogglePlayPause, size = 80.dp, isCompleted = state.isCompleted && !jam.isGuest)
        }
        if (jam.showSkip) {
            val canSkip = jam.isGuest || state.hasNext || state.repeat != RepeatMode.Off
            IconButton(onClick = actions.onNext, enabled = canSkip, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Filled.SkipNext, stringResource(R.string.np_next), Modifier.size(32.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SecondaryRow(
    state: PlayerUiState,
    isFavorite: Boolean,
    actions: PlayerActions,
    sleepTimerActive: Boolean = false,
    mfxActive: Boolean = false,
) {
    val jam = LocalJamPlayerUi.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // Connected button group (DESIGN §6.7): shuffle | repeat. Hidden for a Jam guest (the host's queue rules).
        if (jam.showShuffleRepeat) Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            val shuffleState = stringResource(if (state.isShuffled) R.string.np_state_on else R.string.np_state_off)
            ToggleButton(
                checked = state.isShuffled,
                onCheckedChange = { actions.onToggleShuffle() },
                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                modifier = Modifier.heightIn(min = 48.dp).semantics { stateDescription = shuffleState },
            ) { Icon(Icons.Filled.Shuffle, stringResource(R.string.np_shuffle)) }
            val repeatState = stringResource(
                when (state.repeat) {
                    RepeatMode.Off -> R.string.np_repeat_off
                    RepeatMode.All -> R.string.np_repeat_all
                    RepeatMode.One -> R.string.np_repeat_one
                },
            )
            ToggleButton(
                checked = state.repeat != RepeatMode.Off,
                onCheckedChange = { actions.onCycleRepeat() },
                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                modifier = Modifier.heightIn(min = 48.dp).semantics {
                    role = Role.Button
                    stateDescription = repeatState
                },
            ) {
                Icon(
                    if (state.repeat == RepeatMode.One) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                    stringResource(R.string.np_repeat),
                )
            }
        }
        Spacer(Modifier.weight(1f))
        val context = LocalContext.current
        LocalDisplayPrefs.current.nowPlayingActions.forEach { action ->
            when (action) {
                NowPlayingAction.Favorite -> IconToggleButton(checked = isFavorite, onCheckedChange = { actions.onToggleFavorite() }) {
                    Icon(
                        if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        stringResource(R.string.np_favorite),
                        tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                NowPlayingAction.Mfx -> {
                    val mfxState = stringResource(if (mfxActive) R.string.np_state_on else R.string.np_state_off)
                    if (jam.showMfxControls) IconButton(onClick = actions.onMfx, modifier = Modifier.semantics { stateDescription = mfxState }) {
                        Icon(
                            Icons.Filled.GraphicEq,
                            stringResource(R.string.np_mfx),
                            tint = if (mfxActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                // Hidden when the system offers no output picker (Android 9 and older).
                NowPlayingAction.Output -> if (remember(context) { OutputSwitcher.isAvailable(context) }) {
                    IconButton(onClick = { OutputSwitcher.show(context) }) {
                        Icon(Icons.Filled.Speaker, stringResource(R.string.np_output_switcher), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                NowPlayingAction.Sleep -> {
                    val sleepState = stringResource(if (sleepTimerActive) R.string.np_state_on else R.string.np_state_off)
                    if (jam.showSleepTimer) IconButton(onClick = actions.onSleepTimer, modifier = Modifier.semantics { stateDescription = sleepState }) {
                        Icon(
                            Icons.Filled.Bedtime,
                            stringResource(R.string.np_sleep_timer),
                            tint = if (sleepTimerActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/**
 * View switcher (DESIGN §6.7): connected button group Up next | Lyrics | Related; re-tapping returns to the player.
 * Lyrics takes three taps: lyrics over the cover ([lyricsOnArt]), the full lyrics view, then back to the player.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ViewSwitcher(view: NowPlayingView, onViewChange: (NowPlayingView) -> Unit, lyricsOnArt: Boolean = false) {
    val items = listOf(
        Triple(NowPlayingView.UpNext, Icons.AutoMirrored.Filled.QueueMusic, R.string.np_view_up_next),
        Triple(NowPlayingView.Lyrics, Icons.Filled.Lyrics, R.string.np_view_lyrics),
        Triple(NowPlayingView.Related, Icons.Filled.LibraryMusic, R.string.np_view_related),
    )
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        items.forEachIndexed { i, (target, icon, label) ->
            ToggleButton(
                // Lyrics is a three-step button: on the cover, then the full view, then back (the owner decides which).
                checked = view == target || (target == NowPlayingView.Lyrics && lyricsOnArt),
                onCheckedChange = {
                    onViewChange(if (it || (target == NowPlayingView.Lyrics && lyricsOnArt)) target else NowPlayingView.Player)
                },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    items.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { role = Role.Tab },
            ) {
                Icon(icon, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

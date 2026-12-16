package de.yurtemre.sonora.ui.screens.nowplaying

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.playback.api.PlayerUiState
import de.yurtemre.sonora.playback.api.QueueUiState
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.AlbumArt
import de.yurtemre.sonora.ui.components.ArtSize
import de.yurtemre.sonora.ui.components.displayArtist
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.screens.jam.LocalJamPlayerUi
import de.yurtemre.sonora.ui.theme.SleeveShape

/** How a cover-led style paints the screen behind the controls. */
internal enum class CoverMode { None, Poster, Cinema, Magazine, Spotlight, SplitTone, Polaroid }

/** The cover-led styles (Poster, Cinema, Gallery, Magazine, Spotlight, Split tone, Polaroid) draw their own layout while the player pane is shown. */
internal val NowPlayingStyle.isCoverLed: Boolean
    get() = when (this) {
        NowPlayingStyle.Modern, NowPlayingStyle.Vinyl, NowPlayingStyle.Minimalist -> false
        NowPlayingStyle.Poster, NowPlayingStyle.Cinema, NowPlayingStyle.Gallery,
        NowPlayingStyle.Magazine, NowPlayingStyle.Spotlight, NowPlayingStyle.SplitTone, NowPlayingStyle.Polaroid -> true
    }

/**
 * Every cover-led style but Poster falls back to the full-bleed Poster when the screen is landscape (no room for a
 * tall cover, a title block or a print).
 */
internal fun coverMode(style: NowPlayingStyle, landscape: Boolean): CoverMode = when (style) {
    NowPlayingStyle.Poster -> CoverMode.Poster
    NowPlayingStyle.Cinema -> if (landscape) CoverMode.Poster else CoverMode.Cinema
    NowPlayingStyle.Magazine -> if (landscape) CoverMode.Poster else CoverMode.Magazine
    NowPlayingStyle.Spotlight -> if (landscape) CoverMode.Poster else CoverMode.Spotlight
    NowPlayingStyle.SplitTone -> if (landscape) CoverMode.Poster else CoverMode.SplitTone
    NowPlayingStyle.Polaroid -> if (landscape) CoverMode.Poster else CoverMode.Polaroid
    NowPlayingStyle.Gallery, NowPlayingStyle.Modern, NowPlayingStyle.Vinyl, NowPlayingStyle.Minimalist ->
        if (style == NowPlayingStyle.Gallery && landscape) CoverMode.Poster else CoverMode.None
}

/** Styles whose cover layer paints the whole screen, so the player backdrop setting has nothing to show. */
internal val NowPlayingStyle.ignoresBackdrop: Boolean get() = coverMode(this, landscape = false) != CoverMode.None

private val LightOnCover = Color.White

/** Light text and icons for everything drawn over a cover: the colour scheme is overridden for [content]. */
@Composable
internal fun OnCoverTheme(enabled: Boolean, color: Color = LightOnCover, content: @Composable () -> Unit) {
    if (!enabled) {
        content()
        return
    }
    val cs = MaterialTheme.colorScheme
    val light = remember(cs, color) {
        val c = CoverSchemeMath.colors(color.toArgb(), cs.primary.toArgb(), cs.inversePrimary.toArgb())
        cs.copy(
            onSurface = Color(c.onSurface),
            onSurfaceVariant = Color(c.onSurfaceVariant),
            surface = Color(c.surface),
            surfaceContainerLow = Color(c.surfaceContainerLow),
            surfaceContainerHigh = Color(c.surfaceContainerHigh),
            surfaceContainerLowest = Color(c.surfaceContainerLowest),
            surfaceContainer = Color(c.surfaceContainer),
            surfaceContainerHighest = Color(c.surfaceContainerHighest),
            surfaceVariant = Color(c.surfaceVariant),
            outline = Color(c.outline),
            outlineVariant = Color(c.outlineVariant),
            primary = Color(c.primary),
            onPrimary = Color(c.onPrimary),
            primaryContainer = Color(c.primary),
            onPrimaryContainer = Color(c.onPrimary),
        )
    }
    MaterialTheme(colorScheme = light, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides color, content = content)
    }
}

/**
 * Light system bar icons while a cover-led style is on screen (the cover sits behind the status bar even in the
 * light theme), restored when it leaves. [lightNavIcons] follows the colour under the navigation bar.
 */
@Composable
internal fun CoverSystemBars(active: Boolean, lightNavIcons: Boolean = true) {
    val view = androidx.compose.ui.platform.LocalView.current
    if (view.isInEditMode) return
    androidx.compose.runtime.DisposableEffect(active, lightNavIcons, view) {
        val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            ?: generateSequence(view.context) { (it as? android.content.ContextWrapper)?.baseContext }
                .filterIsInstance<android.app.Activity>().firstOrNull()?.window
        if (!active || window == null) return@DisposableEffect onDispose { }
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
        val oldStatus = controller.isAppearanceLightStatusBars
        val oldNav = controller.isAppearanceLightNavigationBars
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = !lightNavIcons
        onDispose {
            controller.isAppearanceLightStatusBars = oldStatus
            controller.isAppearanceLightNavigationBars = oldNav
        }
    }
}

/** The cover layer behind the header and the controls: the whole screen (Poster) or its upper part (Cinema). */
@Composable
internal fun CoverLayer(song: Song, mode: CoverMode, modifier: Modifier = Modifier, isPlaying: Boolean = false) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        when (mode) {
            CoverMode.None -> Unit
            CoverMode.Poster -> {
                AlbumArt(song.artworkPath, song.album, Modifier.fillMaxSize(), ArtSize.Large, androidx.compose.ui.graphics.RectangleShape, decorative = true, artist = song.artist)
                // Vertical shadows: the header at the top, the title and controls at the bottom (or the right in landscape).
                Box(Modifier.fillMaxWidth().fillMaxHeight(0.22f).align(Alignment.TopCenter).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))))
                if (landscape) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(0.62f).align(Alignment.CenterEnd).background(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f)))))
                } else {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(0.62f).align(Alignment.BottomCenter).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.92f)))))
                }
            }
            CoverMode.Magazine -> MagazineLayer(song)
            CoverMode.Spotlight -> SpotlightLayer(song, isPlaying)
            CoverMode.SplitTone -> SplitToneLayer(song)
            CoverMode.Polaroid -> PolaroidLayer(song)
            CoverMode.Cinema -> {
                Box(Modifier.fillMaxSize().background(Color.Black))
                AlbumArt(song.artworkPath, song.album, Modifier.fillMaxWidth().fillMaxHeight(0.62f).align(Alignment.TopCenter), ArtSize.Large, androidx.compose.ui.graphics.RectangleShape, decorative = true, artist = song.artist)
                Box(Modifier.fillMaxWidth().fillMaxHeight(0.62f).align(Alignment.TopCenter).background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.5f), 0.3f to Color.Transparent, 0.65f to Color.Transparent, 1f to Color.Black)))
            }
        }
    }
}

/**
 * The player pane of the cover-led styles. Poster and Cinema leave the top area to the cover behind (tap = immersive,
 * swipe = previous/next) with the title over its lower edge; Gallery shows a big floating card with centred text.
 */
@Composable
internal fun CoverPlayer(
    style: NowPlayingStyle,
    song: Song,
    state: PlayerUiState,
    isFavorite: Boolean,
    immersive: Boolean,
    view: NowPlayingView,
    onViewChange: (NowPlayingView) -> Unit,
    actions: PlayerActions,
    seekBar: @Composable () -> Unit,
    visualizer: (@Composable () -> Unit)?,
    sleepTimerActive: Boolean,
    mfxActive: Boolean,
    lyricsOnArt: Boolean,
    artLyrics: @Composable () -> Unit,
    queue: QueueUiState?,
    onSkipTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val gallery = style == NowPlayingStyle.Gallery
    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        val asGallery = gallery && !landscape
        val controls: @Composable () -> Unit = {
            visualizer?.invoke()
            seekBar()
            Transport(state, actions)
            if (!immersive) {
                SecondaryRow(state, isFavorite, actions, sleepTimerActive, mfxActive)
                ViewSwitcher(view, onViewChange, lyricsOnArt)
            }
            Spacer(Modifier.height(16.dp))
        }
        if (landscape) {
            Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                CoverTapArea(actions, immersive, lyricsOnArt, artLyrics, Modifier.weight(1f).fillMaxHeight())
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
                    CoverTitle(song, actions, centered = false)
                    Spacer(Modifier.height(12.dp))
                    controls()
                }
            }
            return@BoxWithConstraints
        }
        val pane = CoverPaneContext(
            song, state, isFavorite, immersive, view, onViewChange, actions, seekBar, visualizer,
            sleepTimerActive, mfxActive, lyricsOnArt, artLyrics, queue, onSkipTo,
        )
        when (style) {
            NowPlayingStyle.Magazine -> return@BoxWithConstraints MagazinePane(pane)
            NowPlayingStyle.Spotlight -> return@BoxWithConstraints SpotlightPane(pane)
            NowPlayingStyle.SplitTone -> return@BoxWithConstraints SplitTonePane(pane)
            NowPlayingStyle.Polaroid -> return@BoxWithConstraints PolaroidPane(pane)
            else -> Unit
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            if (asGallery) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val side = minOf(maxWidth, maxHeight - 8.dp).coerceAtLeast(0.dp)
                    Box(Modifier.align(Alignment.Center).size(side).shadow(28.dp, SleeveShape, ambientColor = Color.Black, spotColor = Color.Black)) {
                        ArtworkArea(song, immersive, actions.onToggleImmersive, Modifier.fillMaxSize(), queue, onSkipTo)
                        if (lyricsOnArt) Box(Modifier.matchParentSize().clip(SleeveShape)) { artLyrics() }
                    }
                }
                Spacer(Modifier.height(16.dp))
                CoverTitle(song, actions, centered = true)
                Spacer(Modifier.height(8.dp))
            } else {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    CoverTapArea(actions, immersive, lyricsOnArt, artLyrics, Modifier.fillMaxSize())
                    if (!lyricsOnArt) CoverTitle(song, actions, centered = false, modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 8.dp))
                }
            }
            controls()
        }
    }
}

/** The part of a full-bleed cover that is not a control: tap toggles immersive, a horizontal swipe skips. */
@Composable
internal fun CoverTapArea(
    actions: PlayerActions,
    immersive: Boolean,
    lyricsOnArt: Boolean,
    artLyrics: @Composable () -> Unit,
    modifier: Modifier,
    onTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    tapLabel: String? = null,
    longPressLabel: String? = null,
) {
    val jam = LocalJamPlayerUi.current
    var drag by remember { mutableFloatStateOf(0f) }
    val latestTap by rememberUpdatedState(onTap ?: actions.onToggleImmersive)
    val latestLong by rememberUpdatedState(onLongPress)
    Box(
        modifier
            .pointerInput(jam.showSkip) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = 0f },
                    onDragEnd = {
                        if (jam.showSkip && drag > SWIPE_SKIP_PX) actions.onPrevious()
                        else if (jam.showSkip && drag < -SWIPE_SKIP_PX) actions.onNext()
                        drag = 0f
                    },
                    onDragCancel = { drag = 0f },
                    onHorizontalDrag = { _, delta -> drag += delta },
                )
            }
            .then(
                if (onLongPress == null) Modifier.clickable(onClickLabel = tapLabel) { latestTap() }
                else Modifier
                    .pointerInput(Unit) { detectTapGestures(onTap = { latestTap() }, onLongPress = { latestLong?.invoke() }) }
                    .semantics {
                        onClick(label = tapLabel) { latestTap(); true }
                        onLongClick(label = longPressLabel) { latestLong?.invoke(); true }
                    },
            ),
    ) {
        if (lyricsOnArt) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.45f))) { artLyrics() }
    }
}

private const val SWIPE_SKIP_PX = 120f

/** Title and artist; the artist opens the artist page. Centred under the Gallery card, start-aligned on a cover. */
@Composable
internal fun CoverTitle(song: Song, actions: PlayerActions, centered: Boolean, modifier: Modifier = Modifier) {
    val align = if (centered) TextAlign.Center else TextAlign.Start
    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Text(
            song.displayTitle(),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = align,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            displayArtist(song.artist),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = align,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.heightIn48().clickable { actions.onOpenArtist(song) },
        )
    }
}

private fun Modifier.heightIn48(): Modifier = this.then(Modifier.height(48.dp))

/** Everything a cover-led pane needs, so the per-style panes share one parameter. */
internal class CoverPaneContext(
    val song: Song,
    val state: PlayerUiState,
    val isFavorite: Boolean,
    val immersive: Boolean,
    val view: NowPlayingView,
    val onViewChange: (NowPlayingView) -> Unit,
    val actions: PlayerActions,
    val seekBar: @Composable () -> Unit,
    val visualizer: (@Composable () -> Unit)?,
    val sleepTimerActive: Boolean,
    val mfxActive: Boolean,
    val lyricsOnArt: Boolean,
    val artLyrics: @Composable () -> Unit,
    val queue: QueueUiState?,
    val onSkipTo: (Long) -> Unit,
)

/** The control stack all cover-led panes share: visualizer, seek bar, transport and (unless hidden) secondary row and view switcher. */
@Composable
internal fun CoverControls(c: CoverPaneContext, extras: Boolean = !c.immersive) {
    c.visualizer?.invoke()
    c.seekBar()
    Transport(c.state, c.actions)
    if (extras) {
        SecondaryRow(c.state, c.isFavorite, c.actions, c.sleepTimerActive, c.mfxActive)
        ViewSwitcher(c.view, c.onViewChange, c.lyricsOnArt)
    }
}

/** The cover cropped over the whole layer (no rounding), the base of every full-bleed look. */
@Composable
internal fun FullBleedCover(song: Song, modifier: Modifier = Modifier) {
    AlbumArt(song.artworkPath, song.album, modifier.fillMaxSize(), ArtSize.Large, androidx.compose.ui.graphics.RectangleShape, decorative = true, artist = song.artist)
}

/** A vertical scrim from [from] at the top to [to] at the bottom of a box of [heightFraction], aligned [top] or bottom. */
@Composable
internal fun BoxScope.EdgeScrim(top: Boolean, heightFraction: Float, strong: Float, soft: Float = 0f) {
    val colors = if (top) listOf(Color.Black.copy(alpha = strong), Color.Black.copy(alpha = soft))
    else listOf(Color.Black.copy(alpha = soft), Color.Black.copy(alpha = strong))
    Box(
        Modifier.fillMaxWidth().fillMaxHeight(heightFraction)
            .align(if (top) Alignment.TopCenter else Alignment.BottomCenter)
            .background(Brush.verticalGradient(colors)),
    )
}

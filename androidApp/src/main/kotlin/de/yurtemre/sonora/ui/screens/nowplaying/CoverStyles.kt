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
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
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
import androidx.compose.ui.graphics.RectangleShape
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
import de.yurtemre.sonora.ui.components.backdrop.rememberCornerPalette
import de.yurtemre.sonora.ui.components.fullArt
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

/** The app's own colour scheme, kept while [OnCoverTheme] overrides parts of it, so a style can still reach the real surfaces. */
internal val LocalBaseColorScheme = staticCompositionLocalOf<ColorScheme?> { null }

@Composable
internal fun baseColorScheme(): ColorScheme = LocalBaseColorScheme.current ?: MaterialTheme.colorScheme

/**
 * Popups (menus, dialogs, sheets) opened from a cover-led Now Playing pane must not inherit [OnCoverTheme]'s
 * translucent glass containers: this puts the real app colour scheme (and its onSurface content colour) back.
 * A no-op outside a cover theme.
 */
@Composable
internal fun AppThemedPopup(content: @Composable () -> Unit) {
    val base = LocalBaseColorScheme.current
    if (base == null) {
        content()
        return
    }
    MaterialTheme(colorScheme = base, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides base.onSurface, content = content)
    }
}

/**
 * What a cover-led style paints over the cover, all derived from the app theme: [scrim] is the theme surface (the
 * colour the cover fades into), [backdrop] the colour the controls stand on (the Split tone field, else [scrim]),
 * [secondary] the artist line colour that reaches 4.5:1, and the peak alphas of the header and bottom scrims.
 */
@Immutable
internal class CoverScrims(
    val scrim: Color,
    val backdrop: Color,
    val secondary: Color,
    val topPeak: Float,
    val bottomPeak: Float,
    val darkStatusIcons: Boolean,
    val darkNavIcons: Boolean,
)

/** The share of the bottom peak that reaches the screen edge (Magazine keeps a softer shade under its panel). */
internal const val MAGAZINE_SHADE = 0.7f

@Composable
internal fun rememberCoverScrims(song: Song?, mode: CoverMode): CoverScrims {
    val cs = baseColorScheme()
    val palette = rememberCornerPalette(song?.artworkPath, song?.seedColor)
    val split = if (mode == CoverMode.SplitTone && song != null) rememberSplitToneColors(song) else null
    return remember(cs.surface, cs.onSurface, cs.onSurfaceVariant, palette, song?.seedColor, mode, split) {
        val r = CoverScrimMath.regions(
            palette, song?.seedColor, cs.surface.toArgb(), cs.onSurface.toArgb(), cs.onSurfaceVariant.toArgb(),
            navShare = if (mode == CoverMode.Magazine) MAGAZINE_SHADE else 1f,
        )
        val nav = when {
            split != null -> split.tone
            mode == CoverMode.Cinema -> cs.surface.toArgb()
            else -> r.navBackground
        }
        CoverScrims(
            scrim = cs.surface,
            backdrop = split?.let { Color(it.tone) } ?: cs.surface,
            secondary = Color(split?.onToneVariant ?: r.secondary),
            topPeak = r.topPeak,
            bottomPeak = r.bottomPeak,
            darkStatusIcons = CoverScrimMath.prefersDarkIcons(r.statusBackground),
            darkNavIcons = CoverScrimMath.prefersDarkIcons(nav),
        )
    }
}

/**
 * The app's own colours for everything drawn over a cover: the theme's onSurface text and icons, a readable artist
 * colour and accent, and translucent glass containers, so a cover-led style follows Light, Dark, System, Material You,
 * album-art themes and AMOLED. The colour scheme is overridden for [content] only where the cover needs it.
 */
@Composable
internal fun OnCoverTheme(enabled: Boolean, scrims: CoverScrims, content: @Composable () -> Unit) {
    if (!enabled) {
        content()
        return
    }
    val cs = baseColorScheme()
    val scheme = remember(cs, scrims.backdrop, scrims.secondary) {
        val c = CoverSchemeMath.colors(
            cs.onSurface.toArgb(), scrims.secondary.toArgb(), scrims.backdrop.toArgb(),
            cs.primary.toArgb(), cs.onPrimary.toArgb(), cs.inversePrimary.toArgb(),
        )
        cs.copy(
            onSurface = Color(c.onSurface),
            onSurfaceVariant = Color(c.onSurfaceVariant),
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
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(
            LocalBaseColorScheme provides cs,
            androidx.compose.material3.LocalContentColor provides scheme.onSurface,
            content = content,
        )
    }
}

/**
 * System bar icons that follow the colour under the bars while a cover-led style is on screen ([darkStatusIcons] and
 * [darkNavIcons] come from the scrim colour composited over the cover, so normally the theme's standard: dark icons
 * in the light theme, light in the dark one). The old appearance is restored when it leaves.
 */
@Composable
internal fun CoverSystemBars(active: Boolean, darkStatusIcons: Boolean, darkNavIcons: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    if (view.isInEditMode) return
    androidx.compose.runtime.DisposableEffect(active, darkStatusIcons, darkNavIcons, view) {
        val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            ?: generateSequence(view.context) { (it as? android.content.ContextWrapper)?.baseContext }
                .filterIsInstance<android.app.Activity>().firstOrNull()?.window
        if (!active || window == null) return@DisposableEffect onDispose { }
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
        val oldStatus = controller.isAppearanceLightStatusBars
        val oldNav = controller.isAppearanceLightNavigationBars
        controller.isAppearanceLightStatusBars = darkStatusIcons
        controller.isAppearanceLightNavigationBars = darkNavIcons
        onDispose {
            controller.isAppearanceLightStatusBars = oldStatus
            controller.isAppearanceLightNavigationBars = oldNav
        }
    }
}

/** The cover layer behind the header and the controls: the whole screen (Poster) or its upper part (Cinema). */
@Composable
internal fun CoverLayer(song: Song, mode: CoverMode, modifier: Modifier = Modifier, isPlaying: Boolean = false) {
    val s = rememberCoverScrims(song, mode)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        when (mode) {
            CoverMode.None -> Unit
            CoverMode.Poster -> {
                AlbumArt(song.artworkPath, song.album, Modifier.fillMaxSize(), RectangleShape, decorative = true, artist = song.artist, fullRes = song.fullArt())
                // The theme's surface fades in: at the top for the header, at the bottom (or the right in landscape) for the title and controls.
                EdgeScrim(top = true, heightFraction = 0.22f, scrim = s.scrim, peak = s.topPeak)
                if (landscape) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(0.62f).align(Alignment.CenterEnd).background(Brush.horizontalGradient(*scrimStops(s.scrim, s.bottomPeak, solidFirst = false))))
                } else {
                    EdgeScrim(top = false, heightFraction = 0.7f, scrim = s.scrim, peak = s.bottomPeak)
                }
            }
            CoverMode.Magazine -> MagazineLayer(song, s)
            CoverMode.Spotlight -> SpotlightLayer(song, isPlaying, s)
            CoverMode.SplitTone -> SplitToneLayer(song, s)
            CoverMode.Polaroid -> PolaroidLayer(song, s)
            CoverMode.Cinema -> {
                Box(Modifier.fillMaxSize().background(s.scrim))
                AlbumArt(song.artworkPath, song.album, Modifier.fillMaxWidth().fillMaxHeight(0.62f).align(Alignment.TopCenter), RectangleShape, decorative = true, artist = song.artist, fullRes = song.fullArt())
                Box(
                    Modifier.fillMaxWidth().fillMaxHeight(0.62f).align(Alignment.TopCenter).background(
                        Brush.verticalGradient(
                            0f to s.scrim.copy(alpha = s.topPeak), 0.3f to s.scrim.copy(alpha = 0f), 0.6f to s.scrim.copy(alpha = 0f),
                            0.85f to s.scrim.copy(alpha = 0.55f), 1f to s.scrim,
                        ),
                    ),
                )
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
    AlbumArt(song.artworkPath, song.album, modifier.fillMaxSize(), RectangleShape, decorative = true, artist = song.artist, fullRes = song.fullArt())
}

/** Gradient stops of the theme [scrim] at [peak] alpha, solid at the start (top or left) or at the end, easing out along [CoverScrimMath.FADE]. */
internal fun scrimStops(scrim: Color, peak: Float, solidFirst: Boolean): Array<Pair<Float, Color>> {
    val stops = CoverScrimMath.FADE.map { (d, share) -> (if (solidFirst) d else 1f - d) to scrim.copy(alpha = (share * peak).coerceIn(0f, 1f)) }
    return (if (solidFirst) stops else stops.reversed()).toTypedArray()
}

/** A vertical scrim of the theme [scrim] over [heightFraction] of the layer, solid ([peak] alpha) at the top or bottom edge. */
@Composable
internal fun BoxScope.EdgeScrim(top: Boolean, heightFraction: Float, scrim: Color, peak: Float) {
    Box(
        Modifier.fillMaxWidth().fillMaxHeight(heightFraction)
            .align(if (top) Alignment.TopCenter else Alignment.BottomCenter)
            .background(Brush.verticalGradient(*scrimStops(scrim, peak, solidFirst = top))),
    )
}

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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import de.yurtemre.sonora.ui.components.backdrop.rememberCoverGrid
import de.yurtemre.sonora.ui.theme.BarIconOverride
import de.yurtemre.sonora.ui.theme.LocalBarIconOverride
import de.yurtemre.sonora.ui.theme.LocalTargetColorScheme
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

/**
 * The app's resolved colour scheme: [LocalBaseColorScheme] under a cover theme, else the theme's target scheme (what
 * the animated colours settle on, so solvers keyed on it do not rerun on every frame of a theme transition), else
 * the current scheme.
 */
@Composable
internal fun baseColorScheme(): ColorScheme =
    LocalBaseColorScheme.current ?: LocalTargetColorScheme.current ?: MaterialTheme.colorScheme

/**
 * Where the text of the current cover-led pane sits, measured in the window and shared with the cover layer behind it,
 * so a scrim can be solid exactly where the title (or the landscape text column, or the Magazine headline) starts at
 * any screen size and font scale. Values are NaN until measured.
 */
@Stable
internal class CoverTextMetrics {
    var layerTop by mutableFloatStateOf(0f)
    var layerLeft by mutableFloatStateOf(0f)
    var layerWidth by mutableFloatStateOf(0f)
    var layerHeight by mutableFloatStateOf(0f)
    var titleTop by mutableFloatStateOf(Float.NaN)
    var textLeft by mutableFloatStateOf(Float.NaN)
    var headlineBottom by mutableFloatStateOf(Float.NaN)

    fun titleTopFraction(): Float? = vertical(titleTop)
    fun headlineBottomFraction(): Float? = vertical(headlineBottom)
    fun textLeftFraction(): Float? =
        if (textLeft.isNaN() || layerWidth <= 0f) null else ((textLeft - layerLeft) / layerWidth).coerceIn(0f, 1f)

    private fun vertical(v: Float): Float? =
        if (v.isNaN() || layerHeight <= 0f) null else ((v - layerTop) / layerHeight).coerceIn(0f, 1f)
}

internal val LocalCoverTextMetrics = staticCompositionLocalOf<CoverTextMetrics?> { null }

/** What a cover-led pane reports about its text, see [CoverTextMetrics]. */
internal enum class CoverTextAnchor { TitleTop, TextLeft, HeadlineBottom }

/** Reports this element's position as [anchor] to [metrics] (no-op without them). */
internal fun Modifier.reportCoverText(metrics: CoverTextMetrics?, anchor: CoverTextAnchor): Modifier =
    if (metrics == null) this else this.onGloballyPositioned { c ->
        val p = c.positionInRoot()
        when (anchor) {
            CoverTextAnchor.TitleTop -> metrics.titleTop = p.y
            CoverTextAnchor.TextLeft -> metrics.textLeft = p.x
            CoverTextAnchor.HeadlineBottom -> metrics.headlineBottom = p.y + c.size.height
        }
    }

/**
 * What a cover-led style paints over the cover, all derived from the app theme: [scrim] is the theme surface (the
 * colour the cover fades into), [backdrop] the colour the controls stand on (the Split tone field, else [scrim]),
 * [secondary] and [topSecondary] the artist line colours that reach 4.5:1 under the text and in the header,
 * [controlsUnder] the colours that can really be under the controls (for the accent), the alphas the header scrim
 * ([topPeak]) and the text scrim ([bottomPeak]) hold where the text sits, and where that is: [headerHold] and [textHold]
 * are fractions of the cover's view (the layer height, or its width in landscape for the text).
 */
@Immutable
internal class CoverScrims(
    val scrim: Color,
    val backdrop: Color,
    val secondary: Color,
    val topSecondary: Color,
    val controlsUnder: List<Int>,
    val topPeak: Float,
    val bottomPeak: Float,
    val headerHold: Float,
    val textHold: Float,
    val darkStatusIcons: Boolean,
    val darkNavIcons: Boolean,
)

internal val LocalCoverScrims = staticCompositionLocalOf<CoverScrims?> { null }

/** The share of the bottom peak that reaches the screen edge (Magazine keeps a softer shade under its panel). */
internal const val MAGAZINE_SHADE = 0.7f

/** Alpha of the Magazine panel (the theme's surfaceContainer), shared with the solver for the accent. */
internal const val MAGAZINE_PANEL_ALPHA = 0.84f

/**
 * The scrims of [mode] for [song] on a layer of [widthDp] x [heightDp]. The bands behind the header and the text come
 * from the cover's grid cropped the way the cover is drawn, and the text band starts where the pane reported its
 * title (see [CoverTextMetrics]). Keyed on the app's target scheme, never the animated one.
 */
@Composable
internal fun rememberCoverScrims(song: Song?, mode: CoverMode, widthDp: Float, heightDp: Float): CoverScrims {
    val cs = baseColorScheme()
    val grid = rememberCoverGrid(song?.artworkPath)
    val split = if (mode == CoverMode.SplitTone && song != null) rememberSplitToneColors(song) else null
    val metrics = LocalCoverTextMetrics.current
    val titleTop by remember(metrics) { derivedStateOf { CoverBands.quantizeDown(metrics?.titleTopFraction()) } }
    val textLeft by remember(metrics) { derivedStateOf { CoverBands.quantizeDown(metrics?.textLeftFraction()) } }
    val headlineBottom by remember(metrics) { derivedStateOf { CoverBands.quantizeDown(metrics?.headlineBottomFraction()) } }
    return remember(cs.surface, cs.onSurface, cs.onSurfaceVariant, cs.surfaceContainer, grid, mode, split, widthDp, heightDp, titleTop, textLeft, headlineBottom) {
        val landscape = widthDp > heightDp
        val plan = CoverBands.plan(mode, landscape, widthDp, heightDp, titleTop, textLeft, headlineBottom)
        val topCovers = CoverBands.bandCovers(grid, plan.viewAspect, plan.header)
        val textCovers = CoverBands.bandCovers(grid, plan.viewAspect, plan.text)
        val surface = cs.surface.toArgb()
        val r = CoverScrimMath.regions(
            topCovers, textCovers, surface, cs.onSurface.toArgb(), cs.onSurfaceVariant.toArgb(),
            navShare = if (mode == CoverMode.Magazine) MAGAZINE_SHADE else 1f,
        )
        val nav = when {
            split != null -> split.tone
            mode == CoverMode.Cinema -> surface
            else -> r.navBackground
        }
        val scrimArgb = surface or 0xFF000000.toInt()
        val under = when {
            split != null -> listOf(split.tone)
            mode == CoverMode.Cinema -> listOf(scrimArgb)
            mode == CoverMode.Magazine -> textCovers.map {
                val shaded = CoverSchemeMath.over(CoverSchemeMath.withAlpha(scrimArgb, r.bottomPeak * MAGAZINE_SHADE), it)
                CoverSchemeMath.over(CoverSchemeMath.withAlpha(cs.surfaceContainer.toArgb(), MAGAZINE_PANEL_ALPHA), shaded)
            }
            else -> textCovers.map { CoverSchemeMath.over(CoverSchemeMath.withAlpha(scrimArgb, r.bottomPeak), it) }
        }
        CoverScrims(
            scrim = cs.surface,
            backdrop = split?.let { Color(it.tone) } ?: cs.surface,
            secondary = Color(split?.onToneVariant ?: r.secondary),
            topSecondary = Color(r.topSecondary),
            controlsUnder = under,
            topPeak = r.topPeak,
            bottomPeak = r.bottomPeak,
            headerHold = plan.header.bottom,
            textHold = if (landscape) plan.text.left else plan.text.top,
            darkStatusIcons = CoverScrimMath.prefersDarkIcons(r.statusBackground),
            darkNavIcons = CoverScrimMath.prefersDarkIcons(nav),
        )
    }
}

/**
 * The app's own colours for everything drawn over a cover: the theme's onSurface text and icons, a readable artist
 * colour and accent, and translucent glass containers, so a cover-led style follows Light, Dark, System, Material You,
 * album-art themes and AMOLED. The wrapper is always there (with the app's own scheme when [enabled] is false), so
 * switching between the player and the lyrics or Up next views keeps the content's state.
 */
@Composable
internal fun OnCoverTheme(enabled: Boolean, scrims: CoverScrims, content: @Composable () -> Unit) {
    val cs = baseColorScheme()
    val scheme = remember(cs, enabled, scrims) {
        if (!enabled) cs else {
            val c = CoverSchemeMath.colors(
                cs.onSurface.toArgb(), scrims.secondary.toArgb(), scrims.controlsUnder,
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
    }
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(
            LocalBaseColorScheme provides cs,
            LocalCoverScrims provides scrims,
            androidx.compose.material3.LocalContentColor provides scheme.onSurface,
            content = content,
        )
    }
}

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
 * Asks [SonoraTheme][de.yurtemre.sonora.ui.theme.SonoraTheme], the only owner of the system bar icons, for the icons
 * the colour under each bar needs while a cover-led style fills the window ([active]); [darkStatusIcons] and
 * [darkNavIcons] come from the scrim composited over the cover. The request is withdrawn when it leaves.
 */
@Composable
internal fun CoverSystemBars(active: Boolean, darkStatusIcons: Boolean, darkNavIcons: Boolean) {
    val holder = LocalBarIconOverride.current ?: return
    androidx.compose.runtime.DisposableEffect(active, darkStatusIcons, darkNavIcons, holder) {
        if (active) holder.value = BarIconOverride(darkStatusIcons, darkNavIcons)
        onDispose { holder.value = null }
    }
}

/** The cover layer behind the header and the controls: the whole screen (Poster) or its upper part (Cinema). */
@Composable
internal fun CoverLayer(song: Song, mode: CoverMode, modifier: Modifier = Modifier, isPlaying: Boolean = false) {
    val metrics = LocalCoverTextMetrics.current
    BoxWithConstraints(
        modifier.fillMaxSize().then(
            if (metrics == null) Modifier else Modifier.onGloballyPositioned { c ->
                val p = c.positionInRoot()
                metrics.layerTop = p.y
                metrics.layerLeft = p.x
                metrics.layerWidth = c.size.width.toFloat()
                metrics.layerHeight = c.size.height.toFloat()
            },
        ),
    ) {
        val landscape = maxWidth > maxHeight
        val s = rememberCoverScrims(song, mode, maxWidth.value, maxHeight.value)
        when (mode) {
            CoverMode.None -> Unit
            CoverMode.Poster -> {
                AlbumArt(song.artworkPath, song.album, Modifier.fillMaxSize(), RectangleShape, decorative = true, artist = song.artist, fullRes = song.fullArt())
                // The theme's surface fades in: at the top for the header, at the bottom (or the right in landscape) from where the text starts.
                HeaderScrim(s)
                TextScrim(s, vertical = !landscape, alpha = s.bottomPeak)
            }
            CoverMode.Magazine -> MagazineLayer(song, s)
            CoverMode.Spotlight -> SpotlightLayer(song, isPlaying, s)
            CoverMode.SplitTone -> SplitToneLayer(song, s)
            CoverMode.Polaroid -> PolaroidLayer(song, s)
            CoverMode.Cinema -> {
                Box(Modifier.fillMaxSize().background(s.scrim))
                AlbumArt(song.artworkPath, song.album, Modifier.fillMaxWidth().fillMaxHeight(CoverBands.CINEMA_COVER).align(Alignment.TopCenter), RectangleShape, decorative = true, artist = song.artist, fullRes = song.fullArt())
                // The solved stops (not fixed ones): the header holds its alpha, the title the text alpha, then solid into the surface below the cover.
                Box(
                    Modifier.fillMaxWidth().fillMaxHeight(CoverBands.CINEMA_COVER).align(Alignment.TopCenter).background(
                        Brush.verticalGradient(
                            *cinemaScrimProfile(s.topPeak, s.headerHold, s.bottomPeak, s.textHold, TEXT_RAMP)
                                .map { (pos, a) -> pos to s.scrim.copy(alpha = a) }.toTypedArray(),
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
                Column(
                    Modifier.weight(1f).fillMaxHeight().reportCoverText(LocalCoverTextMetrics.current, CoverTextAnchor.TextLeft)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                ) {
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
        if (lyricsOnArt) Box(Modifier.matchParentSize()) { artLyrics() }
    }
}

private const val SWIPE_SKIP_PX = 120f

/** Title and artist; the artist opens the artist page. Centred under the Gallery card, start-aligned on a cover. */
@Composable
internal fun CoverTitle(song: Song, actions: PlayerActions, centered: Boolean, modifier: Modifier = Modifier) {
    val align = if (centered) TextAlign.Center else TextAlign.Start
    Column(
        modifier.fillMaxWidth().reportCoverText(LocalCoverTextMetrics.current, CoverTextAnchor.TitleTop),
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

/** How far a scrim takes to ease out above the text (fraction of the cover's view). */
internal const val TEXT_RAMP = 0.2f
internal const val HEADER_RAMP = 0.1f

private fun List<Pair<Float, Float>>.toStops(scrim: Color): Array<Pair<Float, Color>> =
    map { (pos, a) -> pos to scrim.copy(alpha = a) }.toTypedArray()

/** The header scrim: the solved alpha from the top edge to the bottom of the header band, then easing out. */
@Composable
internal fun HeaderScrim(s: CoverScrims, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(Brush.verticalGradient(*startScrimProfile(s.topPeak, s.headerHold, HEADER_RAMP).toStops(s.scrim))))
}

/**
 * The scrim under the title and controls: eases in above where the text starts ([CoverScrims.textHold], measured by
 * the pane) and holds the solved [alpha] from there to the end edge (the bottom, or the right in landscape).
 */
@Composable
internal fun TextScrim(s: CoverScrims, vertical: Boolean, alpha: Float, modifier: Modifier = Modifier) {
    val stops = endScrimProfile(alpha, s.textHold, TEXT_RAMP).toStops(s.scrim)
    Box(modifier.fillMaxSize().background(if (vertical) Brush.verticalGradient(*stops) else Brush.horizontalGradient(*stops)))
}

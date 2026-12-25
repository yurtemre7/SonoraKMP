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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Immutable
import de.yurtemre.sonora.ui.theme.ColorTransitionMillis
import de.yurtemre.sonora.ui.theme.EmphasizedEasing
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import de.yurtemre.sonora.ui.components.backdrop.rememberCoverGridLoad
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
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

/**
 * The app's own (animated) colour scheme, kept while [OnCoverTheme] overrides parts of it, so a style can still reach
 * the real surfaces. Everything that is drawn reads this one, so Now Playing tweens with the rest of the app.
 */
internal val LocalBaseColorScheme = staticCompositionLocalOf<ColorScheme?> { null }

/** The scheme the animated one settles on, under a cover theme; solvers and their caches use it, never the per-frame colours. */
internal val LocalBaseTargetScheme = staticCompositionLocalOf<ColorScheme?> { null }

/** The app's animated scheme as drawn: [LocalBaseColorScheme] under a cover theme, else the current scheme. */
@Composable
internal fun baseColorScheme(): ColorScheme = LocalBaseColorScheme.current ?: MaterialTheme.colorScheme

/** The app's target scheme, only as the key and input of the solvers (see [LocalBaseTargetScheme]). */
@Composable
internal fun targetColorScheme(): ColorScheme =
    LocalBaseTargetScheme.current ?: LocalTargetColorScheme.current ?: MaterialTheme.colorScheme

/**
 * Where the text of the current cover-led pane sits, measured relative to the cover layer (so a scale or offset of the
 * whole screen, like predictive back, does not move it) and shared with the layer behind it, so a scrim can be solid
 * exactly where the title (or the landscape text column, or the Magazine headline) starts at any screen size and font
 * scale. Fractions are null until measured.
 */
@Stable
internal class CoverTextMetrics {
    var layer: LayoutCoordinates? = null
    var title: LayoutCoordinates? = null
    var textColumn: LayoutCoordinates? = null
    var headline: LayoutCoordinates? = null
    private var version by mutableIntStateOf(0)

    /** Called after any of the coordinates above was set or moved. */
    fun changed() {
        version++
    }

    private fun box(c: LayoutCoordinates?): Rect? {
        if (version < 0) return null // reads the state, so a changed() re-evaluates the callers
        val l = layer
        if (l == null || !l.isAttached || c == null || !c.isAttached || l.size.width <= 0 || l.size.height <= 0) return null
        return l.localBoundingBoxOf(c, clipBounds = false)
    }

    fun titleTopFraction(): Float? = box(title)?.let { (it.top / layer!!.size.height).coerceIn(0f, 1f) }
    fun headlineBottomFraction(): Float? = box(headline)?.let { (it.bottom / layer!!.size.height).coerceIn(0f, 1f) }

    /** The text column's edge facing the cover: its left edge, or its right edge when [rtl], as a fraction of the layer width. */
    fun textEdgeFraction(rtl: Boolean): Float? =
        box(textColumn)?.let { ((if (rtl) it.right else it.left) / layer!!.size.width).coerceIn(0f, 1f) }
}

internal val LocalCoverTextMetrics = staticCompositionLocalOf<CoverTextMetrics?> { null }

/** What a cover-led pane reports about its text, see [CoverTextMetrics]. */
internal enum class CoverTextAnchor { TitleTop, TextColumn, HeadlineBottom }

/** Reports this element as [anchor] to [metrics] (no-op without them). */
internal fun Modifier.reportCoverText(metrics: CoverTextMetrics?, anchor: CoverTextAnchor): Modifier =
    if (metrics == null) this else this.onGloballyPositioned { c ->
        when (anchor) {
            CoverTextAnchor.TitleTop -> metrics.title = c
            CoverTextAnchor.TextColumn -> metrics.textColumn = c
            CoverTextAnchor.HeadlineBottom -> metrics.headline = c
        }
        metrics.changed()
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
    /** The text column is on the start side (landscape in a right-to-left layout), so its scrim is anchored there. */
    val textAtStart: Boolean,
    val darkStatusIcons: Boolean,
    val darkNavIcons: Boolean,
    /**
     * What the cover layer alone paints under the controls (the player's own panels, such as Magazine's, left out):
     * the panel views put only their veil over it, so their accent is judged on [CoverSchemeMath.panelControlsUnder] of this.
     */
    val layerUnder: List<Int> = controlsUnder,
) {
    /** The same solution drawn with the animated [surface] instead of the target one (the solved alphas only depend on the target). */
    fun withSurface(surface: Color): CoverScrims = CoverScrims(
        surface, if (backdrop == scrim) surface else backdrop, secondary, topSecondary, controlsUnder, topPeak, bottomPeak,
        headerHold, textHold, textAtStart, darkStatusIcons, darkNavIcons, layerUnder,
    )
}

/** The scrims of the cover under the current pane; null whenever no cover theme is active (so it also tells "a cover is behind this"). */
internal val LocalCoverScrims = staticCompositionLocalOf<CoverScrims?> { null }

/** The share of the bottom peak that reaches the screen edge (Magazine keeps a softer shade under its panel). */
internal const val MAGAZINE_SHADE = 0.7f

/** Alpha of the Magazine panel (the theme's surfaceContainer), shared with the solver for the accent. */
internal const val MAGAZINE_PANEL_ALPHA = 0.84f

/**
 * The scrims of [mode] for [song] on a layer of [widthDp] x [heightDp]. The bands behind the header and the text come
 * from the cover's grid cropped the way the cover is drawn, and the text band starts where the pane reported its
 * title (see [CoverTextMetrics]). Keyed on the app's target scheme, never the animated one.
 * The Lyrics, Up next and Related panels use [rememberPanelScrims] instead.
 */
@Composable
internal fun rememberCoverScrims(song: Song?, mode: CoverMode, widthDp: Float, heightDp: Float): CoverScrims {
    val cs = targetColorScheme()
    val load = rememberCoverGridLoad(song?.artworkPath)
    val grid = load.grid
    val split = if (mode == CoverMode.SplitTone && song != null) rememberSplitToneColors(song) else null
    val metrics = LocalCoverTextMetrics.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // The last measured positions are kept when the pane that reported them leaves (the panel views), so the layer behind does not reshape its scrims.
    val lastTitle = remember(metrics) { arrayOfNulls<Float>(1) }
    val lastEdge = remember(metrics, rtl) { arrayOfNulls<Float>(1) }
    val lastHeadline = remember(metrics) { arrayOfNulls<Float>(1) }
    val titleTop by remember(metrics) { derivedStateOf { CoverBands.quantizeDown(metrics?.titleTopFraction())?.also { lastTitle[0] = it } ?: lastTitle[0] } }
    val textEdge by remember(metrics, rtl) { derivedStateOf { CoverBands.quantizeEdge(metrics?.textEdgeFraction(rtl), rtl)?.also { lastEdge[0] = it } ?: lastEdge[0] } }
    val headlineBottom by remember(metrics) { derivedStateOf { CoverBands.quantizeDown(metrics?.headlineBottomFraction())?.also { lastHeadline[0] = it } ?: lastHeadline[0] } }
    val solved = remember(cs.surface, cs.onSurface, cs.onSurfaceVariant, cs.surfaceContainer, grid, mode, split, widthDp, heightDp, rtl, titleTop, textEdge, headlineBottom) {
        if (mode == CoverMode.None) return@remember unusedScrims(cs)
        val landscape = widthDp > heightDp
        val plan = CoverBands.plan(mode, landscape, widthDp, heightDp, titleTop, textEdge, headlineBottom, rtl)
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
        // The layer alone under the controls; Magazine's player adds its translucent panel on top of that.
        val layerUnder = when {
            split != null -> listOf(split.tone)
            mode == CoverMode.Cinema -> listOf(scrimArgb)
            mode == CoverMode.Magazine -> textCovers.map {
                CoverSchemeMath.over(CoverSchemeMath.withAlpha(scrimArgb, r.bottomPeak * MAGAZINE_SHADE), it)
            }
            else -> textCovers.map { CoverSchemeMath.over(CoverSchemeMath.withAlpha(scrimArgb, r.bottomPeak), it) }
        }
        val under = if (mode == CoverMode.Magazine && split == null) {
            layerUnder.map { CoverSchemeMath.over(CoverSchemeMath.withAlpha(cs.surfaceContainer.toArgb(), MAGAZINE_PANEL_ALPHA), it) }
        } else layerUnder
        val textAtStart = landscape && rtl
        // Split tone's player stands its controls on its own opaque tone field; the panel views only have the layer,
        // whose fade still shows the cover under the upper controls on short screens.
        val panelLayerUnder = if (split != null && !landscape) {
            CoverBands.splitTonePanelLayerUnder(grid, widthDp, heightDp, split.tone, FADE_START)
        } else layerUnder
        CoverScrims(
            scrim = cs.surface,
            backdrop = split?.let { Color(it.tone) } ?: cs.surface,
            secondary = Color(split?.onToneVariant ?: r.secondary),
            topSecondary = Color(r.topSecondary),
            controlsUnder = under,
            topPeak = r.topPeak,
            bottomPeak = r.bottomPeak,
            headerHold = plan.header.bottom,
            textHold = if (!landscape) plan.text.top else if (textAtStart) plan.text.right else plan.text.left,
            textAtStart = textAtStart,
            darkStatusIcons = CoverScrimMath.prefersDarkIcons(r.statusBackground),
            darkNavIcons = CoverScrimMath.prefersDarkIcons(nav),
            layerUnder = panelLayerUnder,
        )
    }
    // While the next cover's grid loads, keep the previous scrims rather than flash the strongest one for a frame.
    val kept = remember { arrayOfNulls<CoverScrims>(1) }
    SideEffect { if (!load.loading && mode != CoverMode.None) kept[0] = solved }
    return if (load.loading) kept[0] ?: solved else solved
}

/** Stands in while no cover is behind the player: nothing is drawn with it, so nothing is solved. */
private fun unusedScrims(cs: ColorScheme) = CoverScrims(
    cs.surface, cs.surface, cs.onSurfaceVariant, cs.onSurfaceVariant, emptyList(), 0f, 0f, 0f, 1f,
    textAtStart = false, darkStatusIcons = false, darkNavIcons = false,
)

/**
 * The scrims of the Lyrics, Up next and Related panels, which sit over the style's own cover layer ([mode], the same
 * one the player shows) under one more veil in the theme surface colour. Text can be anywhere, so one alpha is solved
 * ([CoverBands.panelPlan]) for every colour the layer shows: all distinct cover cells and the flat colours it paints.
 * The result carries the veil alpha in [CoverScrims.bottomPeak] and [CoverScrims.topPeak], the secondary colour, the
 * colours under the controls (for the accent) and the bar icons from the top and bottom bands of the composed result.
 * The controls stand where the player's do, so the colours under them are the veil over [layerUnder] (the player
 * solution's [CoverScrims.layerUnder]), not over every cell of the cover (D-119); without it, every cell counts.
 */
@Composable
internal fun rememberPanelScrims(song: Song?, mode: CoverMode, widthDp: Float, heightDp: Float, layerUnder: List<Int>? = null): CoverScrims {
    val cs = targetColorScheme()
    val load = rememberCoverGridLoad(song?.artworkPath)
    val grid = load.grid
    val split = if (mode == CoverMode.SplitTone && song != null) rememberSplitToneColors(song) else null
    val solved = remember(cs.surface, cs.onSurface, cs.onSurfaceVariant, grid, mode, split, widthDp, heightDp, layerUnder) {
        if (mode == CoverMode.None) return@remember unusedScrims(cs)
        val surface = cs.surface.toArgb() or 0xFF000000.toInt()
        val plan = CoverBands.panelPlan(mode, grid, widthDp, heightDp, surface, split?.tone)
        val r = CoverScrimMath.regions(plan.covers, plan.covers, surface, cs.onSurface.toArgb(), cs.onSurfaceVariant.toArgb())
        // A target no veil can reach (a theme whose text does not read on its own surface) is made opaque: the panel then reads as the theme itself does.
        val veil = if (r.reached) r.bottomPeak else 1f
        CoverScrims(
            scrim = cs.surface,
            backdrop = cs.surface,
            secondary = Color(r.secondary),
            topSecondary = Color(r.secondary),
            controlsUnder = CoverSchemeMath.panelControlsUnder(layerUnder, plan.covers, surface, veil),
            topPeak = veil,
            bottomPeak = veil,
            headerHold = 1f,
            textHold = 0f,
            textAtStart = false,
            darkStatusIcons = CoverScrimMath.prefersDarkIcons(CoverScrimMath.colorUnder(plan.statusCovers, surface, veil)),
            darkNavIcons = CoverScrimMath.prefersDarkIcons(CoverScrimMath.colorUnder(plan.navCovers, surface, veil)),
        )
    }
    val kept = remember { arrayOfNulls<CoverScrims>(1) }
    SideEffect { if (!load.loading && mode != CoverMode.None) kept[0] = solved }
    return if (load.loading) kept[0] ?: solved else solved
}

/**
 * Whether the on-cover colour overrides tween: only while they stay present and their target moves (a theme or song
 * colour change), never on the frame they appear or disappear ([hadOverrides] differs from [hasOverrides]) and never
 * under reduced motion.
 */
internal fun coverOverridesTween(hadOverrides: Boolean, hasOverrides: Boolean, reduceMotion: Boolean): Boolean =
    hadOverrides && hasOverrides && !reduceMotion

/**
 * The app's own colours for everything drawn over a cover: the theme's onSurface text and icons, a readable artist
 * colour and accent, and translucent glass containers, so a cover-led style follows Light, Dark, System, Material You,
 * album-art themes and AMOLED. The wrapper is always there (with the app's own scheme when [enabled] is false), so
 * switching between the player and the lyrics or Up next views keeps the content's state.
 */
@Composable
internal fun OnCoverTheme(enabled: Boolean, scrims: CoverScrims, content: @Composable () -> Unit) {
    // Rendered from the animated scheme (so Now Playing tweens with the app); the overrides are solved from the target.
    val animated = baseColorScheme()
    val target = targetColorScheme()
    val overrides = remember(target, enabled, scrims) {
        if (!enabled) null else CoverSchemeMath.colors(
            target.onSurface.toArgb(), scrims.secondary.toArgb(), scrims.controlsUnder,
            target.primary.toArgb(), target.onPrimary.toArgb(), target.inversePrimary.toArgb(),
        )
    }
    // The overrides tween like the rest of the theme (same spec as SonoraTheme), so a new text colour never sits on the
    // old surface. They snap when the overrides appear or disappear (a style or view switch) and under reduced motion;
    // every slot is animated unconditionally so the structure never changes.
    val has = overrides != null
    val had = remember { booleanArrayOf(has) }
    val spec: AnimationSpec<Color> =
        if (coverOverridesTween(had[0], has, LocalReduceMotion.current)) tween(ColorTransitionMillis, easing = EmphasizedEasing) else snap()
    SideEffect { had[0] = has }
    @Composable
    fun tweened(argb: Int?, own: Color): Color = animateColorAsState(argb?.let { Color(it) } ?: own, spec, label = "coverOverride").value
    val onSurface = tweened(overrides?.onSurface, animated.onSurface)
    val onSurfaceVariant = tweened(overrides?.onSurfaceVariant, animated.onSurfaceVariant)
    val containerLowest = tweened(overrides?.surfaceContainerLowest, animated.surfaceContainerLowest)
    val container = tweened(overrides?.surfaceContainer, animated.surfaceContainer)
    val containerHighest = tweened(overrides?.surfaceContainerHighest, animated.surfaceContainerHighest)
    val surfaceVariant = tweened(overrides?.surfaceVariant, animated.surfaceVariant)
    val outline = tweened(overrides?.outline, animated.outline)
    val outlineVariant = tweened(overrides?.outlineVariant, animated.outlineVariant)
    val primary = tweened(overrides?.primary, animated.primary)
    val onPrimary = tweened(overrides?.onPrimary, animated.onPrimary)
    val scheme = if (!has) animated else animated.copy(
        onSurface = onSurface,
        onSurfaceVariant = onSurfaceVariant,
        surfaceContainerLowest = containerLowest,
        surfaceContainer = container,
        surfaceContainerHighest = containerHighest,
        surfaceVariant = surfaceVariant,
        outline = outline,
        outlineVariant = outlineVariant,
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primary,
        onPrimaryContainer = onPrimary,
    )
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(
            LocalBaseColorScheme provides animated,
            LocalBaseTargetScheme provides target,
            LocalCoverScrims provides if (enabled) scrims else null,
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
                metrics.layer = c
                metrics.changed()
            },
        ),
    ) {
        val landscape = maxWidth > maxHeight
        // Solved from the target scheme, drawn with the animated surface.
        val s = rememberCoverScrims(song, mode, maxWidth.value, maxHeight.value).withSurface(baseColorScheme().surface)
        when (mode) {
            CoverMode.None -> Unit
            CoverMode.Poster -> {
                AlbumArt(song.artworkPath, song.album, Modifier.fillMaxSize(), RectangleShape, decorative = true, artist = song.artist, fullRes = song.fullArt(), placeholderText = false)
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
                AlbumArt(song.artworkPath, song.album, Modifier.fillMaxWidth().fillMaxHeight(CoverBands.CINEMA_COVER).align(Alignment.TopCenter), RectangleShape, decorative = true, artist = song.artist, fullRes = song.fullArt(), placeholderText = false)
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
    immersive: Boolean,
    actions: PlayerActions,
    landscape: Boolean,
    controls: ControlsSlot,
    lyricsOnArt: Boolean,
    artLyrics: @Composable () -> Unit,
    queue: QueueUiState?,
    onSkipTo: (Long) -> Unit,
    spotlightExtras: androidx.compose.runtime.MutableState<Boolean>,
    modifier: Modifier = Modifier,
) {
    val gallery = style == NowPlayingStyle.Gallery
    val asGallery = gallery && !landscape
    // Only the pane's own content fades in on the way back from a panel; the controls (one shared composition) never do.
    val fade = LocalPaneContentAlpha.current
    if (landscape) {
        Row(modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverTapArea(song, actions, immersive, lyricsOnArt, artLyrics, Modifier.weight(1f).fillMaxHeight().paneFade(fade))
            Spacer(Modifier.width(16.dp))
            Column(
                Modifier.weight(1f).fillMaxHeight().reportCoverText(LocalCoverTextMetrics.current, CoverTextAnchor.TextColumn)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center,
            ) {
                CoverTitle(song, actions, centered = false, modifier = Modifier.paneFade(fade))
                Spacer(Modifier.height(12.dp))
                controls(!immersive, false)
                Spacer(Modifier.height(16.dp))
            }
        }
        return
    }
    val pane = CoverPaneContext(song, immersive, actions, lyricsOnArt, artLyrics, queue, onSkipTo, controls, spotlightExtras, fade)
    when (style) {
        NowPlayingStyle.Magazine -> return MagazinePane(pane, modifier)
        NowPlayingStyle.Spotlight -> return SpotlightPane(pane, modifier)
        NowPlayingStyle.SplitTone -> return SplitTonePane(pane, modifier)
        NowPlayingStyle.Polaroid -> return PolaroidPane(pane, modifier)
        else -> Unit
    }
    Column(modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        if (asGallery) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().paneFade(fade)) {
                val side = minOf(maxWidth, maxHeight - 8.dp).coerceAtLeast(0.dp)
                Box(Modifier.align(Alignment.Center).size(side).shadow(28.dp, SleeveShape, ambientColor = Color.Black, spotColor = Color.Black)) {
                    ArtworkArea(song, immersive, actions.onToggleImmersive, Modifier.fillMaxSize(), queue, onSkipTo)
                    if (lyricsOnArt) Box(Modifier.matchParentSize().clip(SleeveShape)) { artLyrics() }
                }
            }
            Spacer(Modifier.height(16.dp))
            CoverTitle(song, actions, centered = true, modifier = Modifier.paneFade(fade))
            Spacer(Modifier.height(8.dp))
        } else {
            Box(Modifier.weight(1f).fillMaxWidth().paneFade(fade)) {
                CoverTapArea(song, actions, immersive, lyricsOnArt, artLyrics, Modifier.fillMaxSize())
                if (!lyricsOnArt) CoverTitle(song, actions, centered = false, modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 8.dp))
            }
        }
        controls(!immersive, false)
        Spacer(Modifier.height(16.dp))
    }
}

/** The part of a full-bleed cover that is not a control: tap toggles immersive, a horizontal swipe skips. */
@Composable
internal fun CoverTapArea(
    song: Song,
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
    val description = stringResource(R.string.cd_album_art, song.album)
    val label = tapLabel ?: stringResource(if (immersive) R.string.np_immersive_exit else R.string.np_immersive_enter)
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
                if (onLongPress == null) Modifier.clickable(onClickLabel = label) { latestTap() }
                else Modifier
                    .pointerInput(Unit) { detectTapGestures(onTap = { latestTap() }, onLongPress = { latestLong?.invoke() }) }
                    .semantics {
                        onClick(label = label) { latestTap(); true }
                        onLongClick(label = longPressLabel) { latestLong?.invoke(); true }
                    },
            )
            .semantics { contentDescription = description },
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
    val immersive: Boolean,
    val actions: PlayerActions,
    val lyricsOnArt: Boolean,
    val artLyrics: @Composable () -> Unit,
    val queue: QueueUiState?,
    val onSkipTo: (Long) -> Unit,
    /** The shared control stack (see [ControlsSlot]): every pane calls it exactly once. */
    val controls: ControlsSlot,
    /** Spotlight's shown extras, kept by PlayerView so they survive a trip to a panel. */
    val spotlightExtras: androidx.compose.runtime.MutableState<Boolean>,
    /** The pane content's alpha ([LocalPaneContentAlpha]); never applied to the controls. */
    val fade: () -> Float,
)

/** The control stack all cover-led panes share: visualizer, seek bar, transport and (unless hidden) secondary row and view switcher. */
@Composable
internal fun CoverControls(c: CoverPaneContext, extras: Boolean = !c.immersive) {
    c.controls(extras, false)
}

/** The cover cropped over the whole layer (no rounding), the base of every full-bleed look. */
@Composable
internal fun FullBleedCover(song: Song, modifier: Modifier = Modifier) {
    AlbumArt(song.artworkPath, song.album, modifier.fillMaxSize(), RectangleShape, decorative = true, artist = song.artist, fullRes = song.fullArt(), placeholderText = false)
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
    val profile = if (!vertical && s.textAtStart) startScrimProfile(alpha, s.textHold, TEXT_RAMP) else endScrimProfile(alpha, s.textHold, TEXT_RAMP)
    val stops = profile.toStops(s.scrim)
    Box(modifier.fillMaxSize().background(if (vertical) Brush.verticalGradient(*stops) else Brush.horizontalGradient(*stops)))
}

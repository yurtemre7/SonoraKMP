package de.yurtemre.sonora.ui.screens.settings.appearance

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.PlayerUiState
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.shared.model.PlayerBackdrop
import de.yurtemre.sonora.shared.model.SeekbarStyle
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.TitleStyle
import de.yurtemre.sonora.ui.components.Visualizer
import de.yurtemre.sonora.ui.components.WavySeekBar
import de.yurtemre.sonora.ui.components.backdrop.DEMO_COVER
import de.yurtemre.sonora.ui.components.backdrop.PlayerBackdropView
import de.yurtemre.sonora.ui.screens.nowplaying.ArtLyricsOverlay
import de.yurtemre.sonora.ui.screens.nowplaying.CoverLayer
import de.yurtemre.sonora.ui.screens.nowplaying.CoverMode
import de.yurtemre.sonora.ui.screens.nowplaying.MinimalTime
import de.yurtemre.sonora.ui.screens.nowplaying.NowPlayingView
import de.yurtemre.sonora.ui.screens.nowplaying.CoverTextMetrics
import de.yurtemre.sonora.ui.screens.nowplaying.LocalCoverTextMetrics
import de.yurtemre.sonora.ui.screens.nowplaying.OnCoverTheme
import de.yurtemre.sonora.ui.theme.DialogSystemBarIcons
import de.yurtemre.sonora.ui.screens.nowplaying.rememberCoverScrims
import de.yurtemre.sonora.ui.screens.nowplaying.PlayerActions
import de.yurtemre.sonora.ui.screens.nowplaying.PlayerView
import de.yurtemre.sonora.ui.screens.nowplaying.coverMode
import de.yurtemre.sonora.ui.screens.nowplaying.ignoresBackdrop
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import kotlin.math.min
import kotlin.math.roundToInt

private const val SAMPLE_DURATION_MS = 241_000L
private const val SAMPLE_POSITION_MS = 96_000L

/** Controls in the preview never act: every callback is empty. */
private val NoActions = PlayerActions(
    onTogglePlayPause = {}, onPrevious = {}, onNext = {}, onToggleShuffle = {}, onCycleRepeat = {},
    onToggleFavorite = {}, onToggleImmersive = {}, onOpenAlbum = {}, onOpenArtist = {}, onMfx = {}, onSleepTimer = {},
)

/**
 * Full-screen style preview: a pager with one page per [NowPlayingStyle], each page the real Now Playing layout of
 * that style at full-screen size, scaled into a card. It shows the song that is playing now (cover, title, moving
 * position, play state, visualizer, lyrics on the cover) and a sample only when nothing is loaded. Controls do not
 * act: an absorbing layer sits over each page and only the pager's swipe gets through.
 *
 * It opens by growing out of the tapped card ([origin], window coordinates) and closes the same way in reverse;
 * under reduce motion both are plain fades and the pages crossfade instead of sliding. "Use this style" saves the
 * style (and the previewed background, unless the style hides it) and closes; Back or the close button saves nothing.
 */
@Composable
internal fun StyleFullPreview(
    initial: NowPlayingStyle,
    origin: Offset,
    saved: NowPlayingStyle,
    savedBackdrop: PlayerBackdrop,
    titleStyle: TitleStyle,
    seekbarStyle: SeekbarStyle,
    showVisualizer: Boolean,
    onDismiss: () -> Unit,
    onUse: (NowPlayingStyle, PlayerBackdrop) -> Unit,
) {
    val reduce = LocalReduceMotion.current
    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
    LaunchedEffect(visible.currentState, visible.targetState) {
        if (!visible.currentState && !visible.targetState) onDismiss()
    }
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val origin01 = remember(origin, config, density) {
        if (origin == Offset.Unspecified) TransformOrigin.Center
        else TransformOrigin(
            (origin.x / (config.screenWidthDp * density.density)).coerceIn(0f, 1f),
            (origin.y / (config.screenHeightDp * density.density)).coerceIn(0f, 1f),
        )
    }
    Dialog(
        onDismissRequest = { visible.targetState = false },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val enter = if (reduce) fadeIn(tween(150)) else scaleIn(
            spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.3f, transformOrigin = origin01,
        ) + fadeIn(tween(160))
        val exit = if (reduce) fadeOut(tween(150)) else scaleOut(tween(260), targetScale = 0.3f, transformOrigin = origin01) + fadeOut(tween(200))
        // The dialog has its own window, which SonoraTheme does not own: give it theme-correct bar icons.
        DialogSystemBarIcons()
        AnimatedVisibility(visibleState = visible, enter = enter, exit = exit) {
            PreviewContent(
                initial, saved, savedBackdrop, titleStyle, seekbarStyle, showVisualizer, reduce,
                onClose = { visible.targetState = false },
                onUse = { style, backdrop ->
                    onUse(style, backdrop)
                    visible.targetState = false
                },
            )
        }
    }
}

@Composable
private fun PreviewContent(
    initial: NowPlayingStyle,
    saved: NowPlayingStyle,
    savedBackdrop: PlayerBackdrop,
    titleStyle: TitleStyle,
    seekbarStyle: SeekbarStyle,
    showVisualizer: Boolean,
    reduce: Boolean,
    onClose: () -> Unit,
    onUse: (NowPlayingStyle, PlayerBackdrop) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val playback = koinInject<PlaybackConnection>()
    val player by playback.player.collectAsStateWithLifecycle()
    val position by playback.positionMs.collectAsStateWithLifecycle(0L)
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val styles = StylePreviewPaging.styles
    val pager = rememberPagerState(initialPage = StylePreviewPaging.pageOf(initial)) { styles.size }
    var backdrop by remember { mutableStateOf(savedBackdrop) }
    var lyricsOnArt by remember { mutableStateOf(false) }
    // The bottom bar floats over the pager; the pages get the room above it.
    var barHeight by remember { mutableIntStateOf(0) }

    // The real song while one is loaded (it follows track changes), else a sample.
    val sampleTitle = stringResource(R.string.settings_player_style_sample)
    val sampleArtist = stringResource(R.string.settings_player_style_artist)
    val sample = remember(sampleTitle, sampleArtist) {
        Song(id = -1L, title = sampleTitle, artist = sampleArtist, album = sampleTitle, durationMs = SAMPLE_DURATION_MS, filePath = "")
    }
    val live = player.currentSong
    val song = live ?: sample
    val state = if (live != null) player else PlayerUiState(currentSong = sample, isPlaying = true, durationMs = SAMPLE_DURATION_MS)
    val shownPosition = if (live != null) position else SAMPLE_POSITION_MS

    Box(Modifier.fillMaxSize().background(cs.surfaceContainerLowest)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val designW = constraints.maxWidth
            val designH = constraints.maxHeight
            Column(Modifier.fillMaxSize()) {
                // Top chrome: close button and page dots.
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.style_preview_close)) }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { PageDots(pager.currentPage, styles.size) }
                    Spacer(Modifier.width(48.dp))
                }
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(bottom = with(LocalDensity.current) { barHeight.toDp() }),
                    flingBehavior = PagerDefaults.flingBehavior(
                        pager, snapAnimationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                    ),
                ) { page ->
                    val style = StylePreviewPaging.styleAt(page)
                    val prev = StylePreviewPaging.neighbour(page, -1)
                    val next = StylePreviewPaging.neighbour(page, 1)
                    val label = stringResource(R.string.style_preview_page, page + 1, styles.size, stringResource(style.labelRes))
                    val currentLabel = stringResource(R.string.style_preview_current)
                    val prevLabel = stringResource(R.string.style_preview_previous)
                    val nextLabel = stringResource(R.string.style_preview_next)
                    val isSaved = StylePreviewPaging.isSaved(page, saved)
                    val offset = { (pager.currentPage - page) + pager.currentPageOffsetFraction }
                    val radius = with(LocalDensity.current) { 36.dp.toPx() }
                    Box(
                        Modifier.fillMaxSize()
                            .graphicsLayer {
                                val o = offset()
                                val s = StylePreviewDepth.scale(o, reduce)
                                scaleX = s
                                scaleY = s
                                alpha = StylePreviewDepth.alpha(o, reduce)
                                // Crossfade in place under reduce motion: cancel the pager's slide.
                                if (reduce) translationX = o * size.width
                            }
                            .clearAndSetSemantics {
                                contentDescription = label
                                if (isSaved) stateDescription = currentLabel
                                customActions = buildList {
                                    if (prev != null) add(CustomAccessibilityAction(prevLabel) { scope.launch { pager.animateScrollToPage(prev) }; true })
                                    if (next != null) add(CustomAccessibilityAction(nextLabel) { scope.launch { pager.animateScrollToPage(next) }; true })
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .fitScaled(designW, designH)
                                .graphicsLayer {
                                    shape = RoundedCornerShape(maxOf(radius * 0.45f, StylePreviewDepth.cornerRadius(offset(), radius)))
                                    clip = true
                                },
                        ) {
                            StylePage(
                                style, song, state, shownPosition, backdrop, titleStyle, seekbarStyle,
                                showVisualizer, lyricsOnArt, live != null, reduce, isSaved,
                                coverShift = { StylePreviewDepth.coverShift(offset(), designW.toFloat(), reduce) },
                            )
                        }
                    }
                }
            }
        }
        val current = StylePreviewPaging.styleAt(pager.currentPage)
        BottomBar(
            style = current,
            backdrop = backdrop,
            onBackdrop = { backdrop = it },
            lyricsOnArt = lyricsOnArt,
            onLyricsOnArt = { lyricsOnArt = it },
            reduce = reduce,
            onUse = {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                onUse(current, StylePreviewPaging.backdropToSave(current, backdrop, savedBackdrop))
            },
            modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged { barHeight = it.height },
        )
    }
}

/** One style at full-screen size: backdrop and cover layer (shifted for parallax), then the real player layout. */
@Composable
private fun StylePage(
    style: NowPlayingStyle,
    song: Song,
    state: PlayerUiState,
    positionMs: Long,
    backdrop: PlayerBackdrop,
    titleStyle: TitleStyle,
    seekbarStyle: SeekbarStyle,
    showVisualizer: Boolean,
    lyricsOnArt: Boolean,
    isLive: Boolean,
    reduce: Boolean,
    isSaved: Boolean,
    coverShift: () -> Float,
) {
    val cs = MaterialTheme.colorScheme
    val mode = coverMode(style, landscape = false)
    val duration = maxOf(state.durationMs, positionMs)
    val coverMetrics = remember { CoverTextMetrics() }
    BoxWithConstraints(Modifier.fillMaxSize().background(cs.surface)) {
      CompositionLocalProvider(LocalCoverTextMetrics provides coverMetrics) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationX = coverShift() }) {
            PlayerBackdropView(
                backdrop = backdrop,
                artworkPath = song.artworkPath ?: DEMO_COVER,
                seed = song.seedColor?.let { Color(it) },
                modifier = Modifier.fillMaxSize(),
                animate = !reduce,
            ) {
                if (mode != CoverMode.None) CoverLayer(song, mode, isPlaying = state.isPlaying)
            }
        }
        OnCoverTheme(mode != CoverMode.None, rememberCoverScrims(song, mode, maxWidth.value, maxHeight.value)) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    // The header the real screen has, drawn but not interactive.
                    Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 4.dp)) {
                        Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.padding(12.dp).size(24.dp))
                    }
                    PlayerView(
                        song = song,
                        state = state,
                        isFavorite = false,
                        immersive = false,
                        view = NowPlayingView.Player,
                        onViewChange = {},
                        actions = NoActions,
                        seekBar = {
                            WavySeekBar(
                                positionMs = positionMs, durationMs = duration, isPlaying = state.isPlaying,
                                onSeek = {}, modifier = Modifier.fillMaxWidth(), style = seekbarStyle,
                            )
                        },
                        upNext = {},
                        style = style,
                        titleStyle = titleStyle,
                        visualizer = if (showVisualizer) {
                            { Visualizer(state.isPlaying, Modifier.padding(bottom = 8.dp), live = isLive) }
                        } else null,
                        elapsed = { MinimalTime(positionMs, duration) },
                        lyricsOnArt = lyricsOnArt,
                        artLyrics = { ArtLyricsOverlay(song, { positionMs }) },
                    )
                }
            }
        }
        if (isSaved) {
            Surface(
                shape = CircleShape,
                color = cs.primaryContainer,
                contentColor = cs.onPrimaryContainer,
                modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(top = 52.dp, end = 16.dp),
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.style_preview_current), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        // Absorbs every tap so the controls under it cannot act; drags still reach the pager.
        Box(
            Modifier.fillMaxSize().clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        )
      }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BottomBar(
    style: NowPlayingStyle,
    backdrop: PlayerBackdrop,
    onBackdrop: (PlayerBackdrop) -> Unit,
    lyricsOnArt: Boolean,
    onLyricsOnArt: (Boolean) -> Unit,
    reduce: Boolean,
    onUse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val ignores = style.ignoresBackdrop
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = cs.surfaceContainerHigh,
        shadowElevation = 12.dp,
    ) {
        Column(Modifier.navigationBarsPadding().padding(top = 16.dp, bottom = 12.dp)) {
            AnimatedContent(
                targetState = style,
                transitionSpec = {
                    if (reduce) fadeIn(tween(150)) togetherWith fadeOut(tween(150))
                    else {
                        val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                        (slideInHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { it / 5 * dir } + fadeIn()) togetherWith
                            (slideOutHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { -it / 5 * dir } + fadeOut())
                    }
                },
                label = "styleName",
                modifier = Modifier.padding(horizontal = 20.dp),
            ) { s ->
                Column(Modifier.fillMaxWidth()) {
                    Text(stringResource(s.labelRes), style = MaterialTheme.typography.titleLarge, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(s.descRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        minLines = 3,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "lyrics") {
                    FilterChip(
                        selected = lyricsOnArt,
                        onClick = { onLyricsOnArt(!lyricsOnArt) },
                        label = { Text(stringResource(R.string.style_preview_lyrics_on_cover)) },
                        enabled = style != NowPlayingStyle.Minimalist,
                    )
                }
                items(PlayerBackdrop.entries, key = { it.storageName }) { b ->
                    FilterChip(
                        selected = b == backdrop,
                        onClick = { onBackdrop(b) },
                        label = { Text(stringResource(b.labelRes)) },
                        enabled = !ignores,
                    )
                }
            }
            AnimatedVisibility(ignores) {
                Text(
                    stringResource(R.string.style_preview_backdrop_off),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                )
            }
            Button(
                onClick = onUse,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 56.dp),
                shapes = ButtonDefaults.shapes(),
            ) {
                Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.style_preview_use))
            }
        }
    }
}

/** Page dots: the current one stretches into a pill. Decorative; the pages announce "Style N of M". */
@Composable
private fun PageDots(current: Int, count: Int) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val selected = i == current
            val w by animateDpAsState(if (selected) 18.dp else 6.dp, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium), label = "dot")
            Box(
                Modifier.width(w).height(6.dp).clip(CircleShape)
                    .background(if (selected) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.4f)),
            )
        }
    }
}

/** Measures the child at the full design size and draws it scaled down to fit the space it is given. */
private fun Modifier.fitScaled(designWidth: Int, designHeight: Int): Modifier = layout { measurable, constraints ->
    val k = min(constraints.maxWidth.toFloat() / designWidth, constraints.maxHeight.toFloat() / designHeight).coerceAtLeast(0.01f)
    val placeable = measurable.measure(Constraints.fixed(designWidth, designHeight))
    layout((designWidth * k).roundToInt(), (designHeight * k).roundToInt()) {
        placeable.placeWithLayer(0, 0) {
            scaleX = k
            scaleY = k
            transformOrigin = TransformOrigin(0f, 0f)
        }
    }
}

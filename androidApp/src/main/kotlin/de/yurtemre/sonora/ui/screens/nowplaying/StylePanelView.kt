package de.yurtemre.sonora.ui.screens.nowplaying

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.playback.api.PlayerUiState
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.TitleStyle
import de.yurtemre.sonora.ui.components.displayArtist
import de.yurtemre.sonora.ui.components.displayTitle

/** Whether the Lyrics, Up next and Related panels of [style] have their own layout (cover-led styles and Minimalist) instead of Modern's. */
internal val NowPlayingStyle.hasOwnPanelLayout: Boolean
    get() = isCoverLed || this == NowPlayingStyle.Minimalist

private const val PANEL_FADE_MILLIS = 250

/**
 * The Lyrics, Up next and Related panels of the cover-led styles and Minimalist, so the style chosen in Appearance
 * stays recognisable there. The cover-led styles keep their own cover layer behind everything (the same [CoverMode] as
 * the player, painted by the overlay under one solved veil, see [rememberPanelScrims]) and this lays the panel and the controls over it;
 * Minimalist leads with its one-line title and artist. In landscape the panel takes the left half and the controls
 * scroll on the right, so nothing leaves the safe area; the view switcher stays so the player is one tap away.
 */
@Composable
internal fun StylePanelView(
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
    titleStyle: TitleStyle,
    panel: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val header: @Composable () -> Unit = {
        if (style == NowPlayingStyle.Minimalist) {
            val ts = titleStyle.resolved()
            Spine(song.displayTitle(), Modifier.fillMaxWidth(), horizontal = true, style = ts, centered = !ts.usesSpine)
            Text(
                displayArtist(song.artist),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
        }
    }
    val controls: @Composable () -> Unit = {
        visualizer?.invoke()
        seekBar()
        Transport(state, actions)
        if (!immersive) {
            SecondaryRow(state, isFavorite, actions, sleepTimerActive, mfxActive)
            ViewSwitcher(view, onViewChange)
        }
        Spacer(Modifier.height(16.dp))
    }
    // The panel fades in (about a quarter of a second, none with reduce motion); the cover behind it never moves.
    val reduce = de.yurtemre.sonora.ui.theme.LocalReduceMotion.current
    var shown by remember(view) { mutableStateOf(reduce) }
    LaunchedEffect(view) { shown = true }
    val panelAlpha by animateFloatAsState(
        if (shown) 1f else 0f,
        if (reduce) snap() else tween(PANEL_FADE_MILLIS),
        label = "panelFade",
    )
    val fading: @Composable () -> Unit = { Box(Modifier.fillMaxSize().graphicsLayer { alpha = panelAlpha }) { panel() } }
    BoxWithConstraints(modifier.fillMaxSize()) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight()) { fading() }
                Spacer(Modifier.width(16.dp))
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                ) {
                    header()
                    controls()
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                header()
                Box(Modifier.weight(1f).fillMaxWidth()) { fading() }
                Spacer(Modifier.height(16.dp))
                controls()
            }
        }
    }
}

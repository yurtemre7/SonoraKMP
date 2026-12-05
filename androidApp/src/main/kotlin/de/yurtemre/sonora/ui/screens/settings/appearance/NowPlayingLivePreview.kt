package de.yurtemre.sonora.ui.screens.settings.appearance

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import androidx.compose.material3.Icon
import de.yurtemre.sonora.shared.model.NowPlayingAction
import de.yurtemre.sonora.shared.model.NowPlayingActions
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.shared.model.SeekbarStyle
import de.yurtemre.sonora.ui.components.WavySeekBar
import de.yurtemre.sonora.shared.model.PlayerBackdrop
import de.yurtemre.sonora.shared.model.TitleStyle
import de.yurtemre.sonora.ui.components.Visualizer
import de.yurtemre.sonora.ui.components.backdrop.PlayerBackdropView
import de.yurtemre.sonora.ui.screens.nowplaying.Spine
import de.yurtemre.sonora.ui.screens.nowplaying.rememberSpineFits
import de.yurtemre.sonora.ui.screens.nowplaying.spineWidth
import de.yurtemre.sonora.ui.screens.nowplaying.usesSpine

private val LIVE_WIDTH = 360.dp
private val LIVE_HEIGHT = 740.dp
private val LIVE_SHOWN_WIDTH = 180.dp
private val LIVE_PAD = 24.dp

/**
 * A phone-shaped preview of the whole Now Playing screen with the current backdrop, player style and title style,
 * drawn over the current song's cover (or the demo cover). Composed at 360x740 and scaled down; any change
 * cross-fades. A caption beside it names the combination.
 */
@Composable
internal fun NowPlayingLivePreview(
    backdrop: PlayerBackdrop,
    style: NowPlayingStyle,
    titleStyle: TitleStyle,
    showVisualizer: Boolean,
    art: PreviewArt,
    seekbarStyle: SeekbarStyle = SeekbarStyle.Wavy,
    actions: List<NowPlayingAction> = NowPlayingActions.default,
) {
    val cs = MaterialTheme.colorScheme
    val backdropLabel = stringResource(backdrop.labelRes)
    val styleLabel = stringResource(style.labelRes)
    val titleLabel = stringResource(titleStyle.labelRes)
    val cd = stringResource(R.string.np_preview_cd, backdropLabel, styleLabel, titleLabel)
    val title = art.title ?: stringResource(R.string.settings_title_style_sample)
    val artist = art.artist ?: stringResource(R.string.settings_player_style_artist)

    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Surface(
            modifier = Modifier.clearAndSetSemantics { contentDescription = cd },
            shape = MaterialTheme.shapes.extraLarge,
            color = cs.surfaceContainerLow,
            border = BorderStroke(1.dp, cs.outlineVariant),
        ) {
            Column(Modifier.clipToBounds().scaledTo(LIVE_WIDTH, LIVE_HEIGHT, LIVE_SHOWN_WIDTH)) {
                AnimatedContent(
                    targetState = LiveState(backdrop, style, titleStyle, showVisualizer, seekbarStyle, actions),
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "nowPlayingPreview",
                ) { s ->
                    PlayerBackdropView(
                        backdrop = s.backdrop,
                        artworkPath = art.backdropPath,
                        seed = art.seed,
                        modifier = Modifier.size(LIVE_WIDTH, LIVE_HEIGHT),
                    ) {
                        LiveScreen(s, art, title, artist)
                    }
                }
            }
        }
        Column(Modifier.weight(1f).align(Alignment.CenterVertically), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "$backdropLabel · $styleLabel · $titleLabel",
                style = MaterialTheme.typography.titleSmall,
                color = cs.onSurface,
            )
            AnimatedContent(backdrop, label = "livePreviewDesc") {
                Text(stringResource(it.descRes), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            if (!art.hasSong) {
                Text(
                    stringResource(R.string.np_preview_demo),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private data class LiveState(
    val backdrop: PlayerBackdrop,
    val style: NowPlayingStyle,
    val titleStyle: TitleStyle,
    val showVisualizer: Boolean,
    val seekbarStyle: SeekbarStyle,
    val actions: List<NowPlayingAction>,
)

/** The Now Playing screen itself at 360x740: artwork area, title, optional visualizer, controls. */
@Composable
private fun LiveScreen(s: LiveState, art: PreviewArt, title: String, artist: String) {
    val cs = MaterialTheme.colorScheme
    val fits = rememberSpineFits(title)
    val area = LIVE_WIDTH - LIVE_PAD * 2
    val spine = s.titleStyle.usesSpine
    val cover = if (spine) area - s.titleStyle.spineWidth - 12.dp else area
    Column(Modifier.fillMaxSize().padding(horizontal = LIVE_PAD, vertical = 56.dp)) {
        Row(Modifier.height(cover)) {
            if (spine) {
                Spine(title, Modifier.height(cover).widthIn(max = s.titleStyle.spineWidth), style = s.titleStyle, loopMarquee = true)
                Spacer(Modifier.width(12.dp))
            }
            StyleArtwork(s.style, cover, art.artworkPath, "2:41", artist, MaterialTheme.typography.displayLarge)
        }
        if (!spine || (s.titleStyle == TitleStyle.Hybrid && !fits(cover))) {
            Text(
                title,
                style = if (spine) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineLarge,
                color = cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 20.dp),
            )
        }
        Text(
            artist,
            style = MaterialTheme.typography.titleMedium,
            color = cs.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        Spacer(Modifier.weight(1f))
        if (s.showVisualizer) Visualizer(isPlaying = true, modifier = Modifier.padding(bottom = 16.dp))
        // The real seek bar (it ignores touches in the scaled, semantics-cleared preview) and the shown action buttons.
        WavySeekBar(
            positionMs = 96_000L, durationMs = 241_000L, isPlaying = true, onSeek = {},
            style = s.seekbarStyle,
        )
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
            s.actions.forEach { Icon(it.icon, null, Modifier.padding(12.dp), tint = cs.onSurfaceVariant) }
        }
    }
}

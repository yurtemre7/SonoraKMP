package de.yurtemre.sonora.ui.screens.settings.appearance

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.shared.model.PlayerBackdrop
import de.yurtemre.sonora.shared.model.SeekbarStyle
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import org.koin.compose.koinInject

private val LIVE_WIDTH = 360.dp
private val LIVE_HEIGHT = 740.dp
private val LIVE_SHOWN_WIDTH = 180.dp

/**
 * The real Now Playing screen ([StylePage]) in the chosen style, background and controls, composed at 360x740 and
 * scaled down, with the current song or a sample. The position stands still; any change cross-fades. A tap opens the
 * full-screen preview from here ([onOpen] gets the centre it grows from).
 */
@Composable
internal fun NowPlayingLivePreview(
    backdrop: PlayerBackdrop,
    style: NowPlayingStyle,
    showVisualizer: Boolean,
    seekbarStyle: SeekbarStyle,
    onOpen: (Offset) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val styleLabel = stringResource(style.labelRes)
    val cd = stringResource(R.string.np_preview_cd, styleLabel)
    val player by koinInject<PlaybackConnection>().player.collectAsStateWithLifecycle()
    val live = player.currentSong
    val song = live ?: rememberSampleSong()
    val state = if (live != null) player else samplePlayerState(song)
    val reduce = LocalReduceMotion.current
    var center by remember { mutableStateOf(Offset.Unspecified) }

    val preview = @Composable {
        Surface(
            modifier = Modifier.onGloballyPositioned { center = it.boundsInWindow().center }.clearAndSetSemantics {
                contentDescription = cd
                role = Role.Button
                onClick { onOpen(center); true }
            },
            shape = MaterialTheme.shapes.extraLarge,
            color = cs.surfaceContainerLow,
            border = BorderStroke(1.dp, cs.outlineVariant),
        ) {
            Box {
                Box(Modifier.clipToBounds().scaledTo(LIVE_WIDTH, LIVE_HEIGHT, LIVE_SHOWN_WIDTH)) {
                    AnimatedContent(
                        targetState = LiveState(backdrop, style, showVisualizer, seekbarStyle),
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "nowPlayingPreview",
                    ) { s ->
                        StylePage(
                            s.style, song, state, SAMPLE_POSITION_MS, s.backdrop, s.seekbarStyle, s.showVisualizer,
                            lyricsOnArt = false, isLive = live != null, reduce = reduce, isSaved = false,
                        )
                    }
                }
                // Over the page, so its own buttons never get the tap.
                Box(Modifier.matchParentSize().clickable { onOpen(center) })
            }
        }
    }
    val text = @Composable { modifier: Modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(styleLabel, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            Text(stringResource(style.descRes), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            if (live == null) {
                Text(stringResource(R.string.np_preview_demo), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
    }
    // Beside the preview there is no room for words at large text sizes.
    if (LocalDensity.current.fontScale >= 1.3f) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            preview()
            text(Modifier)
        }
    } else {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            preview()
            text(Modifier.weight(1f).align(Alignment.CenterVertically))
        }
    }
}

private data class LiveState(
    val backdrop: PlayerBackdrop,
    val style: NowPlayingStyle,
    val showVisualizer: Boolean,
    val seekbarStyle: SeekbarStyle,
)

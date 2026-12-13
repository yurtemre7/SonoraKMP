package de.yurtemre.sonora.ui.screens.driving

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.jam.JamController
import de.yurtemre.sonora.jam.JamGuestActions
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.library.DurationFormat
import de.yurtemre.sonora.shared.repo.api.FavoritesRepository
import de.yurtemre.sonora.ui.components.AlbumArt
import de.yurtemre.sonora.ui.components.displayArtist
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.screens.jam.jamPlayerUi
import de.yurtemre.sonora.ui.screens.jam.joinedOrNull
import de.yurtemre.sonora.ui.theme.tabular
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * Minimal, high-contrast Driving / Big-Tap mode: oversized transport buttons, large legible typography,
 * and an optional keep-screen-on toggle — 100% offline with zero Play Services or Android Auto dependencies.
 */
@Composable
fun DrivingModeRoute(
    onExit: () -> Unit,
    playback: PlaybackConnection = koinInject(),
    favorites: FavoritesRepository = koinInject(),
    jamController: JamController = koinInject(),
) {
    val state by playback.player.collectAsStateWithLifecycle()
    val positionMs by playback.positionMs.collectAsStateWithLifecycle(0L)
    val favIds by favorites.favoriteSongs.collectAsStateWithLifecycle(emptyMap())
    val jamState by jamController.state.collectAsStateWithLifecycle()
    val jamUi = jamPlayerUi(jamState)
    val guest = jamState.joinedOrNull()
    val guestActions = remember(jamController) { JamGuestActions(jamController) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var keepScreenOn by rememberSaveable { mutableStateOf(true) }

    val view = LocalView.current
    DisposableEffect(view, keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    val song = state.currentSong
    val isFav = song != null && song.id in favIds

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                FilterChip(
                    selected = keepScreenOn,
                    onClick = { keepScreenOn = !keepScreenOn },
                    label = { Text(stringResource(R.string.driving_mode_keep_screen_on)) },
                    leadingIcon = { Icon(Icons.Rounded.WbSunny, null, Modifier.size(18.dp)) },
                )
                FilledTonalIconButton(
                    onClick = onExit,
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.driving_mode_exit), Modifier.size(28.dp))
                }
            }

            if (song == null) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.driving_mode_nothing_playing),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@Column
            }

            Spacer(Modifier.weight(0.5f))
            AlbumArt(
                model = song.artworkPath,
                title = song.displayTitle(),
                modifier = Modifier.size(168.dp).clip(RoundedCornerShape(20.dp)),
            )
            Spacer(Modifier.height(24.dp))
            Text(
                text = song.displayTitle(),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = displayArtist(song.artist),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(24.dp))
            val duration = maxOf(state.durationMs, positionMs)
            val progress = if (duration > 0L) (positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(DurationFormat.position(positionMs), style = MaterialTheme.typography.titleSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(DurationFormat.position(duration), style = MaterialTheme.typography.titleSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Spacer(Modifier.weight(1f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        guest?.let(guestActions::previous) ?: playback.skipToPrevious()
                    },
                    enabled = jamUi.showSkip && state.hasPrevious,
                    modifier = Modifier.size(84.dp),
                    shape = CircleShape,
                ) {
                    Icon(Icons.Rounded.SkipPrevious, stringResource(R.string.miniplayer_action_previous), Modifier.size(44.dp))
                }

                FilledIconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        when {
                            guest != null -> guestActions.playPause(guest)
                            state.isCompleted -> { playback.seekTo(0); playback.play() }
                            else -> playback.togglePlayPause()
                        }
                    },
                    enabled = jamUi.showPlayPause,
                    modifier = Modifier.size(108.dp),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        stringResource(if (state.isPlaying) R.string.a11y_action_pause else R.string.a11y_action_play),
                        Modifier.size(56.dp),
                    )
                }

                FilledTonalIconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        guest?.let(guestActions::next) ?: playback.skipToNext()
                    },
                    enabled = jamUi.showSkip && state.hasNext,
                    modifier = Modifier.size(84.dp),
                    shape = CircleShape,
                ) {
                    Icon(Icons.Rounded.SkipNext, stringResource(R.string.a11y_action_next), Modifier.size(44.dp))
                }
            }

            Spacer(Modifier.height(24.dp))

            FilledTonalIconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    scope.launch { favorites.toggleSong(song.id, song.filePath) }
                },
                modifier = Modifier.size(68.dp),
                shape = CircleShape,
                colors = if (isFav) {
                    IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                } else {
                    IconButtonDefaults.filledTonalIconButtonColors()
                },
            ) {
                Icon(
                    if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    stringResource(R.string.favorites),
                    Modifier.size(34.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

package de.yurtemre.sonora.ui.screens.driving

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import de.yurtemre.sonora.ui.components.fullArt
import de.yurtemre.sonora.ui.components.displayArtist
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.screens.jam.jamPlayerUi
import de.yurtemre.sonora.ui.screens.jam.joinedOrNull
import de.yurtemre.sonora.ui.theme.tabular
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

private val DrivingArtShape = RoundedCornerShape(24.dp)

/**
 * Minimal, high-contrast Driving / Big-Tap mode: large high-res album artwork, oversized transport buttons,
 * legible typography, and an optional keep-screen-on toggle — 100% offline in portrait and landscape mounts.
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
    val duration = maxOf(state.durationMs, positionMs)
    val progress = if (duration > 0L) (positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f

    val onPrevious = {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        guest?.let(guestActions::previous) ?: playback.skipToPrevious()
    }
    val onPlayPause = {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        when {
            guest != null -> guestActions.playPause(guest)
            state.isCompleted -> { playback.seekTo(0); playback.play() }
            else -> playback.togglePlayPause()
        }
    }
    val onNext = {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        guest?.let(guestActions::next) ?: playback.skipToNext()
    }
    val onToggleFavorite = {
        if (song != null) {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            scope.launch { favorites.toggleSong(song.id, song.filePath) }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            val landscape = maxWidth > maxHeight
            Column(
                modifier = Modifier.fillMaxSize(),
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
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (song != null) {
                            FavoriteButton(isFav = isFav, onClick = onToggleFavorite, sizeDp = 56, iconDp = 28)
                        }
                        FilledTonalIconButton(
                            onClick = onExit,
                            modifier = Modifier.size(56.dp),
                        ) {
                            Icon(Icons.Rounded.Close, stringResource(R.string.driving_mode_exit), Modifier.size(28.dp))
                        }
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

                if (landscape) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier.fillMaxHeight(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = DrivingArtShape,
                                shadowElevation = 10.dp,
                                modifier = Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true),
                            ) {
                                AlbumArt(
                                    model = song.artworkPath,
                                    title = song.displayTitle(),
                                    artist = song.artist,
                                    fullRes = song.fullArt(),
                                    shape = DrivingArtShape,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Spacer(Modifier.width(24.dp))
                        Column(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            verticalArrangement = Arrangement.SpaceEvenly,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            TrackMetadata(
                                title = song.displayTitle(),
                                artist = displayArtist(song.artist),
                            )
                            ProgressSection(
                                progress = progress,
                                positionMs = positionMs,
                                durationMs = duration,
                            )
                            TransportRow(
                                isPlaying = state.isPlaying,
                                canPlayPause = jamUi.showPlayPause,
                                canPrevious = jamUi.showSkip && state.hasPrevious,
                                canNext = jamUi.showSkip && state.hasNext,
                                onPrevious = onPrevious,
                                onPlayPause = onPlayPause,
                                onNext = onNext,
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = DrivingArtShape,
                            shadowElevation = 10.dp,
                            modifier = Modifier.aspectRatio(1f),
                        ) {
                            AlbumArt(
                                model = song.artworkPath,
                                title = song.displayTitle(),
                                artist = song.artist,
                                fullRes = song.fullArt(),
                                shape = DrivingArtShape,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    TrackMetadata(
                        title = song.displayTitle(),
                        artist = displayArtist(song.artist),
                    )
                    Spacer(Modifier.height(16.dp))
                    ProgressSection(
                        progress = progress,
                        positionMs = positionMs,
                        durationMs = duration,
                    )
                    Spacer(Modifier.height(20.dp))
                    TransportRow(
                        isPlaying = state.isPlaying,
                        canPlayPause = jamUi.showPlayPause,
                        canPrevious = jamUi.showSkip && state.hasPrevious,
                        canNext = jamUi.showSkip && state.hasNext,
                        onPrevious = onPrevious,
                        onPlayPause = onPlayPause,
                        onNext = onNext,
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun TrackMetadata(title: String, artist: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = artist,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ProgressSection(progress: Float, positionMs: Long, durationMs: Long) {
    Column(Modifier.fillMaxWidth()) {
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
        )
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                DurationFormat.position(positionMs),
                style = MaterialTheme.typography.titleSmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                DurationFormat.position(durationMs),
                style = MaterialTheme.typography.titleSmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TransportRow(
    isPlaying: Boolean,
    canPlayPause: Boolean,
    canPrevious: Boolean,
    canNext: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalIconButton(
            onClick = onPrevious,
            enabled = canPrevious,
            modifier = Modifier.size(84.dp),
            shape = CircleShape,
        ) {
            Icon(Icons.Rounded.SkipPrevious, stringResource(R.string.miniplayer_action_previous), Modifier.size(44.dp))
        }

        FilledIconButton(
            onClick = onPlayPause,
            enabled = canPlayPause,
            modifier = Modifier.size(104.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Icon(
                if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                stringResource(if (isPlaying) R.string.a11y_action_pause else R.string.a11y_action_play),
                Modifier.size(54.dp),
            )
        }

        FilledTonalIconButton(
            onClick = onNext,
            enabled = canNext,
            modifier = Modifier.size(84.dp),
            shape = CircleShape,
        ) {
            Icon(Icons.Rounded.SkipNext, stringResource(R.string.a11y_action_next), Modifier.size(44.dp))
        }
    }
}

@Composable
internal fun FavoriteButton(isFav: Boolean, onClick: () -> Unit, sizeDp: Int, iconDp: Int) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = Modifier.size(sizeDp.dp),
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
            stringResource(if (isFav) R.string.remove_from_favorites else R.string.add_to_favorites),
            Modifier.size(iconDp.dp),
        )
    }
}

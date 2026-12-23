package de.yurtemre.sonora.ui.screens.nowplaying

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.db.SongDao
import de.yurtemre.sonora.shared.lyrics.LrclibClient
import de.yurtemre.sonora.shared.lyrics.LrclibResult
import de.yurtemre.sonora.shared.lyrics.LyricsQuality
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.net.allowsOnline
import de.yurtemre.sonora.shared.scan.FetchedLyricsStore
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.format.timeText
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

private enum class FetchState { Idle, Busy, NotFound, Failed, Unavailable }

/**
 * "No lyrics" state with an explicit *Get lyrics* action (ROADMAP §3.2 LRCLIB): one request for this song, only when
 * tapped. With the online switches off nothing is sent; the state explains and links to Settings > Online features.
 * A hit is saved in app-private storage ([FetchedLyricsStore]) and [onFetched] reloads the view.
 */
@Composable
fun GetLyricsEmpty(
    song: Song,
    store: FetchedLyricsStore,
    onFetched: () -> Unit,
    onOpenOnlineSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings = koinInject<SettingsRepository>()
    val client = koinInject<LrclibClient>()
    val songDao = koinInject<SongDao>()
    val current by settings.settings.collectAsStateWithLifecycle(initialValue = null)
    val allowed = current?.allowsOnline(OnlineFeature.Lyrics) == true
    var state by remember(song.id) { mutableStateOf(FetchState.Idle) }
    // Set while lookups rest after repeated failures; the button is then *Try now*.
    var pausedUntil by remember(song.id) { mutableStateOf<Long?>(null) }
    val scope = rememberCoroutineScope()
    val subtitle = when {
        !allowed -> stringResource(R.string.lyrics_get_online_off)
        state == FetchState.NotFound -> stringResource(R.string.lyrics_get_not_found)
        state == FetchState.Unavailable && pausedUntil != null ->
            stringResource(R.string.lyrics_get_paused, timeText(Instant.ofEpochMilli(pausedUntil!!)))
        state == FetchState.Unavailable -> stringResource(R.string.lyrics_get_unreachable)
        state == FetchState.Failed -> stringResource(R.string.lyrics_get_failed)
        else -> stringResource(R.string.lyrics_empty_subtitle)
    }
    EmptyState(
        icon = Icons.Outlined.Lyrics,
        title = stringResource(R.string.lyrics_empty_title),
        subtitle = subtitle,
        modifier = modifier,
        action = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!allowed) {
                    Button(onClick = onOpenOnlineSettings) { Text(stringResource(R.string.lyrics_get_open_settings)) }
                } else {
                    Button(
                        enabled = state != FetchState.Busy,
                        onClick = {
                            val tryNow = state == FetchState.Unavailable
                            state = FetchState.Busy
                            scope.launch {
                                if (tryNow) client.resume()
                                val result = client.find(song.title, song.artist, song.album, ((song.durationMs + 500) / 1000).toInt())
                                state = when (result) {
                                    is LrclibResult.Found -> if (LyricsQuality.isPlaceholderText(result.text)) {
                                        FetchState.NotFound // an "instrumental" note is not lyrics
                                    } else {
                                        withContext(Dispatchers.IO) {
                                            store.save(song.filePath, result.text)
                                            if (song.id > 0L) songDao.updateHasLyrics(listOf(song.id), true)
                                        }
                                        onFetched()
                                        FetchState.Idle
                                    }
                                    LrclibResult.NotFound -> FetchState.NotFound
                                    LrclibResult.Failed -> FetchState.Failed
                                    is LrclibResult.Unavailable -> {
                                        pausedUntil = result.untilMs
                                        FetchState.Unavailable
                                    }
                                    LrclibResult.Disabled -> FetchState.Idle
                                }
                            }
                        },
                    ) {
                        Text(
                            stringResource(
                                when (state) {
                                    FetchState.Busy -> R.string.lyrics_get_busy
                                    FetchState.Unavailable -> R.string.lyrics_try_now
                                    else -> R.string.lyrics_get_button
                                },
                            ),
                        )
                    }
                    Text(
                        stringResource(R.string.lyrics_get_privacy_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        },
    )
}

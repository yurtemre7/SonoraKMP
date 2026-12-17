package de.yurtemre.sonora.ui.screens.nowplaying

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.Lyrics
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Lyrics shown over the cover (first tap on Lyrics): the cover veiled in the theme surface under the previous / current / next line of
 * synced lyrics. Fills its parent (the sleeve) and takes no touches, so swiping to skip and tapping for immersive
 * still reach the cover below. Songs without synced lyrics get a one-line note instead. [positionMs] is read lazily
 * so position ticks only recompose when the active line changes.
 */
private sealed interface ArtLyricsLoad {
    data object Loading : ArtLyricsLoad
    data object None : ArtLyricsLoad
    data class Loaded(val lyrics: Lyrics) : ArtLyricsLoad
}

@Composable
fun ArtLyricsOverlay(song: Song, positionMs: () -> Long, modifier: Modifier = Modifier) {
    val resolver = org.koin.compose.koinInject<de.yurtemre.sonora.shared.scan.LyricsResolver>()
    val songDao = org.koin.compose.koinInject<de.yurtemre.sonora.shared.db.SongDao>()
    val load by produceState<ArtLyricsLoad>(ArtLyricsLoad.Loading, song.id, song.filePath) {
        value = ArtLyricsLoad.Loading
        val loaded = withContext(Dispatchers.IO) {
            runCatching { resolver.load(song.filePath)?.lyrics }.getOrNull()
                .also { if (it == null) runCatching { clearStaleLyricsFlag(songDao, song) } }
        }
        value = if (loaded == null) ArtLyricsLoad.None else ArtLyricsLoad.Loaded(loaded)
    }
    // The veil is the theme surface (light in light mode, dark in dark mode, true black on AMOLED) at the opacity
    // that keeps the dimmest text at 4.5:1 over any cover; the text is the theme's own onSurface colours.
    // Keyed on the theme's target colours: the animated scheme changes every frame of a theme transition.
    val cs = targetColorScheme()
    val veil = remember(cs.surface, cs.onSurface, cs.onSurfaceVariant) {
        // The cover is unknown, so solve against the worst cases (black and white) with the shared scrim solver.
        val covers = listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        val scrim = cs.surface.toArgb() or 0xFF000000.toInt()
        maxOf(
            CoverScrimMath.regionAlpha(covers, scrim, cs.onSurface.toArgb() or 0xFF000000.toInt()),
            CoverScrimMath.regionAlpha(covers, scrim, cs.onSurfaceVariant.toArgb() or 0xFF000000.toInt()),
        )
    }
    Box(modifier.fillMaxSize().background(baseColorScheme().surface.copy(alpha = veil)), contentAlignment = Alignment.Center) {
        when (val l = load) {
            ArtLyricsLoad.Loading -> Unit
            ArtLyricsLoad.None -> Text(
                stringResource(R.string.lyrics_empty_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp),
            )
            is ArtLyricsLoad.Loaded -> {
                val synced = l.lyrics.takeIf { it.isSynchronized && it.lines.isNotEmpty() }
                if (synced != null) {
                    key(song.id, song.filePath) {
                        LiveLines(synced, positionMs)
                    }
                } else {
                    Text(
                        stringResource(if (l.lyrics.lines.isEmpty()) R.string.lyrics_empty_title else R.string.np_lyrics_art_plain),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveLines(lyrics: Lyrics, positionMs: () -> Long) {
    val lines = lyrics.lines
    val reduceMotion = LocalReduceMotion.current
    val currentPositionMs by rememberUpdatedState(positionMs)
    val active by remember(lines) { derivedStateOf { lines.indexOfLast { it.timeMs <= currentPositionMs() } } }
    Crossfade(
        targetState = active,
        animationSpec = if (reduceMotion) snap() else tween(300),
        label = "artLyrics",
    ) { index ->
        var entered by remember { mutableStateOf(reduceMotion) }
        LaunchedEffect(Unit) { entered = true }
        val scale by animateFloatAsState(
            targetValue = if (entered) 1f else 0.94f,
            animationSpec = if (reduceMotion) snap() else tween(300),
            label = "artLyricScale",
        )
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                lines.getOrNull(index - 1)?.text.orEmpty(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                lines.getOrNull(index)?.text?.ifBlank { "♪" } ?: "♪",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
            )
            lines.getOrNull(index)?.secondaryText?.let { sub ->
                Text(
                    sub,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                lines.getOrNull(index + 1)?.text.orEmpty(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

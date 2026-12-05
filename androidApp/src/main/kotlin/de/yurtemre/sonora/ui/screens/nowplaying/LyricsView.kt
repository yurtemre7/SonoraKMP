package de.yurtemre.sonora.ui.screens.nowplaying

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.LyricLine
import de.yurtemre.sonora.shared.model.Lyrics
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.scan.FetchedLyricsStore
import de.yurtemre.sonora.shared.scan.LyricsLocator
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

private sealed interface LyricsLoad {
    data object Loading : LyricsLoad
    data object None : LyricsLoad
    data class Loaded(val lyrics: Lyrics, val fromLrclib: Boolean) : LyricsLoad
}

private const val MANUAL_SCROLL_PAUSE_MS = 4_000L

/**
 * Lyrics (UI-31, LIB-24): synced .lrc auto-scrolls with the active line centred vertically (Cobalt, emphasized),
 * tap a line to seek, a manual scroll pauses auto-scroll for 4 s; plain .txt scrolls freely.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LyricsView(
    song: Song,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onOpenOnlineSettings: () -> Unit = {},
) {
    val store = koinInject<FetchedLyricsStore>()
    var reload by remember { mutableIntStateOf(0) }
    val load by produceState<LyricsLoad>(LyricsLoad.Loading, song.id, song.filePath, reload) {
        // The user's own sidecar/embedded lyrics win over a copy fetched from LRCLIB.
        value = withContext(Dispatchers.IO) {
            LyricsLocator.load(song.filePath)?.let { LyricsLoad.Loaded(it, fromLrclib = false) }
                ?: store.load(song.filePath)?.let { LyricsLoad.Loaded(it, fromLrclib = true) }
                ?: LyricsLoad.None
        }
    }
    when (val l = load) {
        LyricsLoad.Loading -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
        LyricsLoad.None -> GetLyricsEmpty(song, store, { reload++ }, onOpenOnlineSettings, modifier.fillMaxSize())
        is LyricsLoad.Loaded -> Column(modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                if (l.lyrics.isSynchronized) SyncedLyrics(l.lyrics, positionMs, onSeek, Modifier)
                else PlainLyrics(l.lyrics, Modifier)
            }
            if (l.fromLrclib) Text(
                stringResource(R.string.lyrics_credit_lrclib),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun SyncedLyrics(lyrics: Lyrics, positionMs: Long, onSeek: (Long) -> Unit, modifier: Modifier) {
    val lines = lyrics.lines
    val listState = rememberLazyListState()
    val haptics = LocalHapticFeedback.current
    val active = remember(lines, positionMs) { lines.indexOfLast { it.timeMs <= positionMs }.coerceAtLeast(0) }
    var autoScrolling by remember { mutableStateOf(false) }
    var pausedUntil by remember { mutableLongStateOf(0L) }

    // Any user-driven scroll pauses auto-scroll for 4 s.
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling && !autoScrolling) pausedUntil = System.currentTimeMillis() + MANUAL_SCROLL_PAUSE_MS
        }
    }
    LaunchedEffect(active, pausedUntil) {
        val wait = pausedUntil - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        // Wait for the first layout (opening the view) before measuring.
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
        autoScrolling = true
        try {
            // Far away: jump near it first so the line is laid out and can be measured.
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == active }) {
                listState.scrollToItem(active)
                snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.index == active } }.first { it } // next layout
            }
            // Centre the line's middle on the viewport's middle (works for wrapped multi-line entries too).
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.index == active }
            if (item != null) {
                val viewportCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                val delta = item.offset + item.size / 2f - viewportCenter
                if (kotlin.math.abs(delta) > 1f) listState.animateScrollBy(delta)
            }
        } finally {
            autoScrolling = false
        }
    }
    // Half the height above and below, so the first and last lines can also reach the centre.
    BoxWithConstraints(modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = maxHeight / 2),
    ) {
        itemsIndexed(lines, key = { i, line -> "$i-${line.timeMs}" }) { i, line ->
            val isActive = i == active
            val color by animateColorAsState(
                if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                MaterialTheme.motionScheme.fastEffectsSpec(), label = "lyricColor",
            )
            val scale by animateFloatAsState(
                if (isActive) 1.06f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "lyricScale",
            )
            val seekLabel = stringResource(R.string.lyrics_line_seek)
            val sung = MaterialTheme.colorScheme.primary
            val upcoming = MaterialTheme.colorScheme.onSurfaceVariant
            val reduce = LocalReduceMotion.current
            val wordHighlight = isActive && line.words.isNotEmpty()
            val text = if (wordHighlight) {
                wordHighlightText(line, lines.getOrNull(i + 1)?.timeMs, positionMs, sung, upcoming, smooth = !reduce)
            } else AnnotatedString(line.text)
            Text(
                text = text,
                color = color,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.fillMaxWidth()
                    .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        pausedUntil = 0L
                        onSeek(line.timeMs)
                    }
                    .semantics { onClick(label = seekLabel) { onSeek(line.timeMs); true } }
                    .padding(vertical = 10.dp),
            )
        }
    }
    }
}

/**
 * Enhanced-LRC karaoke text: sung words in [sung], upcoming in [upcoming]; the current word fades between them
 * with its progress unless [smooth] is false (reduce motion), where it snaps to [sung] when it starts.
 */
private fun wordHighlightText(
    line: LyricLine, nextLineMs: Long?, positionMs: Long, sung: Color, upcoming: Color, smooth: Boolean,
): AnnotatedString = buildAnnotatedString {
    val words = line.words
    val current = words.indexOfLast { it.startMs <= positionMs }
    words.forEachIndexed { i, w ->
        val color = when {
            i < current -> sung
            i == current -> if (!smooth) sung else {
                val end = words.getOrNull(i + 1)?.startMs ?: nextLineMs?.coerceAtMost(w.startMs + 5_000) ?: (w.startMs + 1_000)
                val span = (end - w.startMs).coerceAtLeast(1)
                lerp(upcoming, sung, ((positionMs - w.startMs).toFloat() / span).coerceIn(0f, 1f))
            }
            else -> upcoming
        }
        withStyle(SpanStyle(color = color)) { append(w.text) }
    }
}

@Composable
private fun PlainLyrics(lyrics: Lyrics, modifier: Modifier) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp)) {
        itemsIndexed(lyrics.lines, key = { i, _ -> i }) { _, line ->
            Text(line.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 4.dp))
        }
    }
}

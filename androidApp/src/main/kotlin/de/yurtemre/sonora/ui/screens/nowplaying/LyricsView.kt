package de.yurtemre.sonora.ui.screens.nowplaying

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import de.yurtemre.sonora.platform.LyricCardShare
import de.yurtemre.sonora.platform.LyricCardStyle
import de.yurtemre.sonora.shared.lyrics.LyricCard
import de.yurtemre.sonora.ui.components.displayArtist
import de.yurtemre.sonora.ui.components.displayTitle
import kotlinx.coroutines.launch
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import de.yurtemre.sonora.shared.db.SongDao
import de.yurtemre.sonora.shared.scan.LyricsResolver
import de.yurtemre.sonora.ui.components.AppDropdownMenu
import de.yurtemre.sonora.ui.components.AppMenuItem
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.stateDescription
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import kotlinx.coroutines.CoroutineScope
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
 * Keeps the song's `has_lyrics` flag equal to what the lyrics view shows ([shown]). The sync already decides it from the
 * content; this catches what it cannot know yet, such as embedded lyrics of a MediaStore song whose tags it never reads
 * (learnt by `LyricsResolver.load(song)` for the next sync too) or a sidecar edited since the last sync.
 */
internal suspend fun syncLyricsFlag(songDao: SongDao, song: Song, shown: Boolean) {
    if (song.id > 0L && songDao.getById(song.id)?.let { it.hasLyrics != shown } == true) songDao.updateHasLyrics(listOf(song.id), shown)
}

/**
 * Lyrics (UI-31, LIB-24): synced .lrc auto-scrolls with the active line centred vertically (Cobalt, emphasized),
 * tap a line to seek, a manual scroll pauses auto-scroll for 4 s; plain .txt scrolls freely.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LyricsView(
    song: Song,
    positionMs: () -> Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onOpenOnlineSettings: () -> Unit = {},
    snackbarHostState: SnackbarHostState? = null,
) {
    val store = koinInject<FetchedLyricsStore>()
    val resolver = koinInject<LyricsResolver>()
    val songDao = koinInject<SongDao>()
    val context = LocalContext.current
    val res = LocalResources.current
    val settingsRepo = koinInject<de.yurtemre.sonora.shared.settings.SettingsRepository>()
    val offsetMs by remember(song.filePath) { settingsRepo.lyricsOffset(song.filePath) }
        .collectAsStateWithLifecycle(0L)
    val offsetScope = rememberCoroutineScope()
    var showOffsetBar by remember(song.filePath) { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val load by produceState<LyricsLoad>(LyricsLoad.Loading, song.id, song.filePath, reload) {
        value = LyricsLoad.Loading
        // One resolver decides: the song's own lyrics (unless hidden or a placeholder), then a fetched LRCLIB copy.
        value = withContext(Dispatchers.IO) {
            runCatching {
                resolver.load(song)?.let { LyricsLoad.Loaded(it.lyrics, it.fromLrclib) } ?: LyricsLoad.None
            }.getOrDefault(LyricsLoad.None).also { runCatching { syncLyricsFlag(songDao, song, it is LyricsLoad.Loaded) } }
        }
    }
    val hiddenOriginal by produceState(false, song.filePath, reload) {
        value = withContext(Dispatchers.IO) { resolver.isHidden(song.filePath) }
    }
    val removedLabel = res.getString(R.string.lyrics_removed)
    val failedLabel = res.getString(R.string.lyrics_remove_failed)
    val undoLabel = res.getString(R.string.lyrics_removed_undo)
    // Outlives this view: the snackbar and its Undo must still work after the user leaves the Lyrics tab.
    val appScope = koinInject<CoroutineScope>()
    suspend fun setFlag(has: Boolean) = withContext(Dispatchers.IO) {
        if (song.id > 0L) songDao.updateHasLyrics(listOf(song.id), has)
    }
    val removeLyrics: () -> Unit = {
        appScope.launch {
            val before = withContext(Dispatchers.IO) {
                (if (song.id > 0L) songDao.getById(song.id)?.hasLyrics else null) ?: song.hasLyrics
            }
            val removal = withContext(Dispatchers.IO) { resolver.remove(song.filePath, before) }
            if (removal == null) {
                withContext(Dispatchers.Main) { Toast.makeText(context, failedLabel, Toast.LENGTH_SHORT).show() }
                return@launch
            }
            setFlag(withContext(Dispatchers.IO) { resolver.hasLyricsFlag(song.filePath) })
            reload++
            val host = snackbarHostState
            if (host == null) {
                withContext(Dispatchers.Main) { Toast.makeText(context, removedLabel, Toast.LENGTH_SHORT).show() }
                return@launch
            }
            host.currentSnackbarData?.dismiss()
            val result = host.showSnackbar(removedLabel, actionLabel = undoLabel, withDismissAction = true)
            if (result == SnackbarResult.ActionPerformed) {
                withContext(Dispatchers.IO) { resolver.undo(removal) }
                setFlag(removal.hadFlag) // exactly the value from before, whatever a quick check would say
                reload++
            }
        }
    }
    val showOriginal: () -> Unit = {
        offsetScope.launch {
            withContext(Dispatchers.IO) { resolver.showOriginal(song.filePath) }
            setFlag(withContext(Dispatchers.IO) { resolver.hasLyricsFlag(song.filePath) })
            reload++
        }
    }
    val saveToFile = rememberLyricsFileSaver(store, resolver, appScope, snackbarHostState, onSaved = { reload++ })
    when (val l = load) {
        LyricsLoad.Loading -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
        LyricsLoad.None -> Box(modifier.fillMaxSize()) {
            GetLyricsEmpty(song, store, { reload++ }, onOpenOnlineSettings, Modifier.fillMaxSize())
            if (hiddenOriginal) Box(Modifier.align(Alignment.TopEnd).padding(horizontal = 8.dp)) {
                LyricsMenu(canRemove = false, canShowOriginal = true, onRemove = removeLyrics, onShowOriginal = showOriginal)
            }
        }
        is LyricsLoad.Loaded -> Column(modifier.fillMaxSize()) {
            LyricsOffsetBar(
                offsetMs = offsetMs,
                showOffset = l.lyrics.isSynchronized,
                expanded = showOffsetBar,
                onToggle = { showOffsetBar = !showOffsetBar },
                onAdjust = { next ->
                    offsetScope.launch { settingsRepo.setLyricsOffset(song.filePath, next) }
                },
                menu = {
                    LyricsMenu(
                        canRemove = true, canShowOriginal = hiddenOriginal, onRemove = removeLyrics, onShowOriginal = showOriginal,
                        // Library songs only: a CUE track has no file of its own, a Jam song is not in the library.
                        onSaveToFile = if (l.fromLrclib && song.id > 0L) ({ saveToFile(song) }) else null,
                    )
                },
            )
            Box(Modifier.weight(1f)) {
                androidx.compose.runtime.key(song.id, song.filePath) {
                    if (l.lyrics.isSynchronized) SyncedLyrics(
                        lyrics = l.lyrics,
                        positionMs = { de.yurtemre.sonora.shared.lyrics.LyricsOffset.adjustedPosition(positionMs(), offsetMs) },
                        onSeek = { lineMs -> onSeek(de.yurtemre.sonora.shared.lyrics.LyricsOffset.seekPositionForLine(lineMs, offsetMs)) },
                        song = song,
                        fromLrclib = l.fromLrclib,
                        modifier = Modifier,
                    )
                    else PlainLyrics(l.lyrics, Modifier)
                }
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
private fun LyricsOffsetBar(
    offsetMs: Long,
    showOffset: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAdjust: (Long) -> Unit,
    menu: @Composable () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.End,
    ) {
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            if (showOffset) androidx.compose.material3.AssistChip(
                onClick = onToggle,
                label = {
                    Text(
                        stringResource(
                            R.string.lyrics_offset_pill,
                            de.yurtemre.sonora.shared.lyrics.LyricsOffset.formatTenths(offsetMs),
                        ),
                    )
                },
            )
            menu()
        }
        if (showOffset && expanded) {
            // Wraps with large text.
            androidx.compose.foundation.layout.FlowRow(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            ) {
                androidx.compose.material3.TextButton(
                    onClick = { onAdjust(offsetMs - de.yurtemre.sonora.shared.lyrics.LyricsOffset.STEP_LARGE_MS) },
                ) { Text(stringResource(R.string.lyrics_offset_minus_large)) }
                androidx.compose.material3.TextButton(
                    onClick = { onAdjust(offsetMs - de.yurtemre.sonora.shared.lyrics.LyricsOffset.STEP_SMALL_MS) },
                ) { Text(stringResource(R.string.lyrics_offset_minus_small)) }
                androidx.compose.material3.TextButton(
                    onClick = { onAdjust(0L) },
                    enabled = offsetMs != 0L,
                ) { Text(stringResource(R.string.lyrics_offset_reset)) }
                androidx.compose.material3.TextButton(
                    onClick = { onAdjust(offsetMs + de.yurtemre.sonora.shared.lyrics.LyricsOffset.STEP_SMALL_MS) },
                ) { Text(stringResource(R.string.lyrics_offset_plus_small)) }
                androidx.compose.material3.TextButton(
                    onClick = { onAdjust(offsetMs + de.yurtemre.sonora.shared.lyrics.LyricsOffset.STEP_LARGE_MS) },
                ) { Text(stringResource(R.string.lyrics_offset_plus_large)) }
            }
        }
    }
}

/**
 * Overflow menu of the lyrics view: save fetched lyrics next to the song, remove the lyrics (never touches the music
 * files) or bring hidden originals back.
 */
@Composable
private fun LyricsMenu(
    canRemove: Boolean, canShowOriginal: Boolean, onRemove: () -> Unit, onShowOriginal: () -> Unit,
    onSaveToFile: (() -> Unit)? = null,
) {
    if (!canRemove && !canShowOriginal) return
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.lyrics_menu_more)) }
        // The menu must keep the app's colours when a cover-led style puts the cover theme under this view.
        AppThemedPopup {
            AppDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                if (onSaveToFile != null) AppMenuItem(Icons.Rounded.Save, stringResource(R.string.lyrics_save_file), { open = false; onSaveToFile() })
                if (canRemove) AppMenuItem(Icons.Rounded.Delete, stringResource(R.string.lyrics_remove), { open = false; onRemove() })
                if (canShowOriginal) AppMenuItem(Icons.Rounded.Visibility, stringResource(R.string.lyrics_show_original), { open = false; onShowOriginal() })
            }
        }
    }
}

@Composable
internal fun SyncedLyrics(
    lyrics: Lyrics, positionMs: () -> Long, onSeek: (Long) -> Unit, song: Song, fromLrclib: Boolean, modifier: Modifier,
) {
    val lines = lyrics.lines
    val latestPositionMs by rememberUpdatedState(positionMs)
    val listState = rememberLazyListState()
    val haptics = LocalHapticFeedback.current
    var sheetIndex by remember { mutableStateOf<Int?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val cardStyle = LyricCardStyle(
        background = colors.primaryContainer.toArgb(),
        foreground = colors.onPrimaryContainer.toArgb(),
        accent = colors.onPrimaryContainer.copy(alpha = 0.7f).toArgb(),
        brand = stringResource(R.string.app_title),
        creditLrclib = stringResource(R.string.lyric_card_credit),
    )
    val cardFailed = stringResource(R.string.lyric_card_failed)
    var autoScrolling by remember { mutableStateOf(false) }
    var pausedUntil by remember { mutableLongStateOf(0L) }
    sheetIndex?.let { idx ->
        val line = lines.getOrNull(idx)
        val content = line?.let {
            LyricCard.contentFor(lines, idx, song.displayTitle(), displayArtist(song.artist), fromLrclib)
        }
        if (line == null) sheetIndex = null else AppThemedPopup { LyricLineSheet(
            line = content?.line ?: line.text,
            canShare = content != null,
            onReplay = { pausedUntil = 0L; onSeek(line.timeMs) },
            onShare = {
                if (content != null) scope.launch {
                    val ok = withContext(Dispatchers.IO) { LyricCardShare.share(context, content, line.timeMs, cardStyle) }
                    if (!ok) Toast.makeText(context, cardFailed, Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { sheetIndex = null },
        ) }
    }
    val active by remember(lines) {
        derivedStateOf {
            val pos = latestPositionMs()
            lines.indexOfLast { it.timeMs <= pos }.coerceAtLeast(0)
        }
    }

    // Any user-driven scroll pauses auto-scroll for 4 s.
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling && !autoScrolling) pausedUntil = System.currentTimeMillis() + MANUAL_SCROLL_PAUSE_MS
        }
    }
    LaunchedEffect(active, pausedUntil, lines) {
        if (lines.isEmpty()) return@LaunchedEffect
        val target = active.coerceIn(0, lines.lastIndex)
        val wait = pausedUntil - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        // Wait for the first layout (opening the view) before measuring.
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
        autoScrolling = true
        try {
            // Far away: jump near it first so the line is laid out and can be measured.
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == target }) {
                listState.scrollToItem(target)
                snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.index == target } }.first { it } // next layout
            }
            // Centre the line's middle on the viewport's middle (works for wrapped multi-line entries too).
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.index == target }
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
            val optionsLabel = stringResource(R.string.lyric_line_options)
            val currentLabel = stringResource(R.string.lyrics_line_current)
            val sung = MaterialTheme.colorScheme.primary
            val upcoming = MaterialTheme.colorScheme.onSurfaceVariant
            val reduce = LocalReduceMotion.current
            val wordHighlight = isActive && line.words.isNotEmpty()
            val text = if (wordHighlight) {
                wordHighlightText(line, lines.getOrNull(i + 1)?.timeMs, latestPositionMs(), sung, upcoming, smooth = !reduce)
            } else AnnotatedString(line.text)
            Column(
                modifier = Modifier.fillMaxWidth()
                    .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }
                    .combinedClickable(
                        onLongClickLabel = optionsLabel,
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            sheetIndex = i
                        },
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                            pausedUntil = 0L
                            onSeek(line.timeMs)
                        },
                    )
                    .semantics {
                        onClick(label = seekLabel) { onSeek(line.timeMs); true }
                        if (isActive) stateDescription = currentLabel
                    }
                    .padding(vertical = 10.dp),
            ) {
                Text(
                    text = text,
                    color = color,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                )
                line.secondaryText?.let { sub ->
                    Text(
                        text = sub,
                        color = lyricSubColor(LocalCoverScrims.current != null, color, MaterialTheme.colorScheme.onSurfaceVariant, isActive),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
    }
}

/**
 * The colour of a translation or romanization line: the line colour dimmed while on the app's own backdrop; over a
 * cover ([onCover]) the opaque [onSurfaceVariant], which the scrim is solved for (4.5:1), because a dimmed colour would not reach it.
 */
internal fun lyricSubColor(onCover: Boolean, lineColor: Color, onSurfaceVariant: Color, isActive: Boolean): Color =
    if (onCover) onSurfaceVariant else lineColor.copy(alpha = if (isActive) 0.95f else 0.85f)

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

/** Long-press sheet for one synced line: replay from its timestamp, or share just that line as a local card. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun LyricLineSheet(line: String, canShare: Boolean, onReplay: () -> Unit, onShare: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            Text(
                line,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.lyric_line_replay)) },
                leadingContent = { Icon(Icons.Rounded.PlayArrow, null) },
                modifier = Modifier.clickable { onReplay(); onDismiss() },
            )
            if (canShare) ListItem(
                headlineContent = { Text(stringResource(R.string.lyric_line_share_card)) },
                leadingContent = { Icon(Icons.Rounded.Share, null) },
                modifier = Modifier.clickable { onShare(); onDismiss() },
            )
        }
    }
}

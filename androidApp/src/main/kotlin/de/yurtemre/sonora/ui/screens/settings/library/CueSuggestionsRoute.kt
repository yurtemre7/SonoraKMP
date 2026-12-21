package de.yurtemre.sonora.ui.screens.settings.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.AudioChain
import de.yurtemre.sonora.playback.PlayerFactory
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.library.cue.CuePoints
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.CueAccept
import de.yurtemre.sonora.shared.repo.api.CueRepository
import de.yurtemre.sonora.shared.repo.api.CueSubject
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.ui.components.AlbumArt
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.components.ScreenExplainer
import de.yurtemre.sonora.ui.format.DurationFormat
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.stats.previewMediaItem
import de.yurtemre.sonora.ui.theme.SleeveRowShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** How long a preview plays before it stops by itself. */
internal const val CUE_PREVIEW_MS = 12_000L

/** One nudge of the suggested start. */
internal const val CUE_NUDGE_MS = 2_000L

/** The two previews of a row: the song from 0:00, or from the (possibly nudged) suggested start. */
internal enum class CuePreviewKind { Original, WithCue }

private data class PreviewTarget(val songId: Long, val kind: CuePreviewKind, val fromMs: Long)

/** A suggestion on the review screen: the song and the start the rule suggested. */
private data class SuggestionItem(val song: Song, val suggestedMs: Long)

private fun Song.cueSubject() = CueSubject(id, filePath, durationMs)

/**
 * Suggestions for every library song (D-122): songs with skip history, no user cue and no dismissal. Off the main
 * thread; the bulk repository call runs two queries in all, never one per song.
 */
private suspend fun computeSuggestions(repo: CueRepository, songs: List<Song>): List<SuggestionItem> =
    withContext(Dispatchers.Default) {
        val starts = repo.suggestedStarts(songs.filter { it.id >= 0 }.map { it.cueSubject() })
        songs.mapNotNull { s -> starts[s.id]?.let { SuggestionItem(s, it) } }
    }

/**
 * Settings › Library › Suggested cue points (D-122): every skip-based start suggestion in one list. Each row plays the
 * first seconds of the song as it is and from the suggested start (one short-lived preview player owned by this
 * screen, never the main queue), nudges the start by 2 s, and accepts, dismisses or marks it for *Accept all marked*.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CueSuggestionsRoute(onBack: () -> Unit) {
    val cueRepo: CueRepository = koinInject()
    val library: LibraryRepository = koinInject()
    val playback: PlaybackConnection = koinInject()
    val context = LocalContext.current
    val resources = LocalResources.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val songs by library.songs.collectAsStateWithLifecycle(initialValue = null)

    // Computed once per screen open, from the first library list; later library emissions keep the rows (and marks).
    var items by remember { mutableStateOf<List<SuggestionItem>?>(null) }
    var starts by remember { mutableStateOf<Map<Long, Long>>(emptyMap()) }
    var marked by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val loaded = songs != null
    LaunchedEffect(loaded) {
        val list = songs ?: return@LaunchedEffect
        if (items == null) items = computeSuggestions(cueRepo, list)
    }

    // One preview player, created on the first preview, with its own AudioChain (never the main player's processors).
    var previewPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var active by remember { mutableStateOf<PreviewTarget?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    // Whether main playback was playing when the first preview started; it resumes only then.
    var resumeMain by remember { mutableStateOf(false) }

    fun stopPreview() {
        previewPlayer?.let { it.stop(); it.clearMediaItems() }
        active = null
        progress = 0f
        if (resumeMain) {
            resumeMain = false
            playback.play()
        }
    }

    fun startPreview(song: Song, kind: CuePreviewKind, fromMs: Long) {
        val player = previewPlayer ?: PlayerFactory.create(
            context.applicationContext, handleAudioFocus = true, chain = AudioChain(),
        ).also { previewPlayer = it }
        if (playback.player.value.isPlaying) {
            if (active == null) resumeMain = true
            playback.pause()
        }
        active = PreviewTarget(song.id, kind, fromMs)
        progress = 0f
        player.setMediaItem(previewMediaItem(song), fromMs)
        player.prepare()
        player.play()
    }

    fun togglePreview(song: Song, kind: CuePreviewKind, fromMs: Long) {
        val a = active
        if (a != null && a.songId == song.id && a.kind == kind) stopPreview() else startPreview(song, kind, fromMs)
    }

    val stopOnEnd by rememberUpdatedState(::stopPreview)
    DisposableEffect(previewPlayer) {
        val player = previewPlayer
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) stopOnEnd()
            }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    DisposableEffect(Unit) {
        onDispose {
            previewPlayer?.let { it.stop(); it.release() }
            if (resumeMain) {
                resumeMain = false
                playback.play()
            }
        }
    }
    // Leaving the app stops the preview (and gives main playback back).
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (active != null) stopPreview() }
    // Progress ticker and the ~12 s auto stop. Measured from the start point, so buffering never eats preview time.
    LaunchedEffect(active) {
        val target = active ?: return@LaunchedEffect
        while (true) {
            val player = previewPlayer ?: break
            val played = (player.currentPosition - target.fromMs).coerceAtLeast(0L)
            progress = (played.toFloat() / CUE_PREVIEW_MS).coerceIn(0f, 1f)
            if (played >= CUE_PREVIEW_MS) {
                stopPreview()
                break
            }
            delay(100L)
        }
    }

    fun message(text: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(text)
        }
    }

    fun remove(ids: Set<Long>) {
        if (active?.let { it.songId in ids } == true) stopPreview()
        items = items?.filterNot { it.song.id in ids }
        marked = marked - ids
        starts = starts - ids
    }

    fun startOf(item: SuggestionItem) = starts[item.song.id] ?: item.suggestedMs

    fun nudge(item: SuggestionItem, deltaMs: Long) {
        val next = CuePoints.nudgedStart(startOf(item), deltaMs, item.song.durationMs)
        starts = starts + (item.song.id to next)
        val a = active
        if (a != null && a.songId == item.song.id && a.kind == CuePreviewKind.WithCue) {
            startPreview(item.song, CuePreviewKind.WithCue, next)
        }
    }

    fun accept(item: SuggestionItem) {
        val start = startOf(item)
        remove(setOf(item.song.id))
        scope.launch(NonCancellable) { cueRepo.acceptSuggestion(item.song.id, item.song.filePath, start) }
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        message(resources.getString(R.string.sheets_cue_saved))
    }

    fun dismiss(item: SuggestionItem) {
        remove(setOf(item.song.id))
        scope.launch(NonCancellable) { cueRepo.dismissSuggestion(item.song.id, item.song.filePath) }
        message(resources.getString(R.string.cue_review_dismissed))
    }

    fun acceptMarked() {
        val chosen = items.orEmpty().filter { it.song.id in marked }
        if (chosen.isEmpty()) return
        val accepts = chosen.map { CueAccept(it.song.id, it.song.filePath, startOf(it)) }
        remove(chosen.mapTo(HashSet()) { it.song.id })
        scope.launch(NonCancellable) {
            val n = cueRepo.acceptSuggestions(accepts)
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            message(resources.getQuantityString(R.plurals.cue_review_accepted, n, n))
        }
    }

    val list = items
    val markedCount = list.orEmpty().count { it.song.id in marked }
    SettingsScaffold(
        title = stringResource(R.string.cue_review_title),
        onBack = onBack,
        snackbar = snackbar,
        bottomBar = {
            if (markedCount > 0) {
                Surface(tonalElevation = 3.dp) {
                    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Button(
                            onClick = ::acceptMarked,
                            modifier = Modifier.fillMaxWidth().testTag("cue_review_accept_marked"),
                        ) { Text(pluralStringResource(R.plurals.cue_review_accept_marked, markedCount, markedCount)) }
                    }
                }
            }
        },
    ) {
        if (list == null) return@SettingsScaffold
        if (list.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    icon = Icons.Rounded.ContentCut,
                    title = stringResource(R.string.cue_review_empty_title),
                    subtitle = stringResource(R.string.cue_review_empty_subtitle),
                    modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                )
            }
            return@SettingsScaffold
        }
        item(key = "explainer") { ScreenExplainer(stringResource(R.string.cue_review_explainer)) }
        items(list, key = { it.song.id }) { item ->
            val a = active?.takeIf { it.songId == item.song.id }
            SuggestionRow(
                song = item.song,
                startMs = startOf(item),
                marked = item.song.id in marked,
                playing = a?.kind,
                progress = progress,
                onToggleMark = {
                    val id = item.song.id
                    marked = if (id in marked) marked - id else marked + id
                },
                onPlay = { kind ->
                    togglePreview(item.song, kind, if (kind == CuePreviewKind.Original) 0L else startOf(item))
                },
                onNudge = { delta -> nudge(item, delta) },
                onAccept = { accept(item) },
                onDismiss = { dismiss(item) },
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestionRow(
    song: Song,
    startMs: Long,
    marked: Boolean,
    playing: CuePreviewKind?,
    progress: Float,
    onToggleMark: () -> Unit,
    onPlay: (CuePreviewKind) -> Unit,
    onNudge: (Long) -> Unit,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
) {
    val start = DurationFormat.clockMs(startMs)
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp).testTag("cue_review_row_${song.id}")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val markDesc = stringResource(R.string.cue_review_mark_desc, song.title)
            Checkbox(
                checked = marked,
                onCheckedChange = { onToggleMark() },
                modifier = Modifier.semantics { contentDescription = markDesc },
            )
            AlbumArt(song.artworkPath, song.title, Modifier.size(48.dp), shape = SleeveRowShape, decorative = true, artist = song.artist)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    song.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(R.string.cue_review_start, start),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("cue_review_start_${song.id}"),
                )
            }
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(start = 48.dp, top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PreviewButton(
                label = stringResource(R.string.cue_review_play_original),
                playDesc = stringResource(R.string.cue_review_play_original_desc, song.title),
                stopDesc = stringResource(R.string.cue_review_stop_desc, song.title),
                playing = playing == CuePreviewKind.Original,
                progress = progress,
                onClick = { onPlay(CuePreviewKind.Original) },
            )
            PreviewButton(
                label = stringResource(R.string.cue_review_play_cue),
                playDesc = stringResource(R.string.cue_review_play_cue_desc, song.title, start),
                stopDesc = stringResource(R.string.cue_review_stop_desc, song.title),
                playing = playing == CuePreviewKind.WithCue,
                progress = progress,
                onClick = { onPlay(CuePreviewKind.WithCue) },
            )
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(start = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val earlier = stringResource(R.string.cue_review_earlier_desc)
            val later = stringResource(R.string.cue_review_later_desc)
            TextButton(onClick = { onNudge(-CUE_NUDGE_MS) }, modifier = Modifier.semantics { contentDescription = earlier }) {
                Text(stringResource(R.string.cue_review_earlier))
            }
            TextButton(onClick = { onNudge(CUE_NUDGE_MS) }, modifier = Modifier.semantics { contentDescription = later }) {
                Text(stringResource(R.string.cue_review_later))
            }
            Spacer(Modifier.weight(1f))
            val dismissDesc = stringResource(R.string.cue_review_dismiss_desc, song.title)
            val acceptDesc = stringResource(R.string.cue_review_accept_desc, song.title)
            TextButton(onClick = onDismiss, modifier = Modifier.semantics { contentDescription = dismissDesc }) {
                Text(stringResource(R.string.sheets_cue_dismiss))
            }
            FilledTonalButton(
                onClick = onAccept,
                modifier = Modifier.semantics { contentDescription = acceptDesc }.testTag("cue_review_accept_${song.id}"),
            ) { Text(stringResource(R.string.sheets_cue_accept)) }
        }
    }
}

/** ▶ Original / ▶ With cue: a stop icon and a small ring while it plays; TalkBack hears the state. */
@Composable
private fun PreviewButton(
    label: String,
    playDesc: String,
    stopDesc: String,
    playing: Boolean,
    progress: Float,
    onClick: () -> Unit,
) {
    val state = stringResource(if (playing) R.string.cue_review_state_playing else R.string.cue_review_state_stopped)
    val desc = if (playing) stopDesc else playDesc
    val content: @Composable () -> Unit = {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            if (playing) {
                CircularProgressIndicator(progress = { progress }, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(12.dp))
            } else {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(label)
    }
    val modifier = Modifier.semantics {
        contentDescription = desc
        stateDescription = state
    }
    if (playing) {
        FilledTonalButton(onClick = onClick, modifier = modifier, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) { content() }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) { content() }
    }
}

/**
 * The Settings › Library and Collector's ledger entry: the screen's title and how many suggestions are waiting
 * ("12 suggestions"), counted off the main thread with the same bulk call the screen uses.
 */
@Composable
fun CueSuggestionsRow(onOpen: () -> Unit) {
    val cueRepo: CueRepository = koinInject()
    val library: LibraryRepository = koinInject()
    val songs by library.songs.collectAsStateWithLifecycle(initialValue = null)
    val count by produceState<Int?>(null, songs) {
        val list = songs ?: return@produceState
        value = computeSuggestions(cueRepo, list).size
    }
    val n = count
    SettingsRow(
        title = stringResource(R.string.cue_review_title),
        subtitle = when {
            n == null -> stringResource(R.string.cue_review_settings_sub)
            n == 0 -> stringResource(R.string.cue_review_settings_none)
            else -> pluralStringResource(R.plurals.cue_review_settings_count, n, n)
        },
        icon = Icons.Rounded.ContentCut,
        chevron = true,
        onClick = onOpen,
    )
}

package de.yurtemre.sonora.ui.sheets

import de.yurtemre.sonora.jam.ranNow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.graphics.toArgb
import de.yurtemre.sonora.platform.SleeveCardContent
import de.yurtemre.sonora.platform.SleeveCardShare
import de.yurtemre.sonora.platform.SleeveCardStyle
import de.yurtemre.sonora.shared.library.DurationFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.platform.ShareHelper
import de.yurtemre.sonora.loudness.PlayingSongAnalysis
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.library.MoodQueue
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.FavoritesRepository
import de.yurtemre.sonora.shared.repo.api.RatingsRepository
import de.yurtemre.sonora.ui.screens.podcasts.rememberPodcastMoves
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * State for [SongActionsHost]. Call [show] from a row's long-press (or "more" button); the host then
 * walks the user through actions → playlist selector / song info.
 */
@Stable
class SongActionsState {
    internal enum class Mode { Actions, Playlist, Info, Edit }

    var song: Song? by mutableStateOf(null)
        private set
    internal var mode: Mode by mutableStateOf(Mode.Actions)

    val isVisible: Boolean get() = song != null

    fun show(song: Song) {
        this.song = song
        mode = Mode.Actions
    }

    /** Opens the song info sheet directly. */
    fun showInfo(song: Song) {
        this.song = song
        mode = Mode.Info
    }

    /** Opens the playlist selector directly. */
    fun showAddToPlaylist(song: Song) {
        this.song = song
        mode = Mode.Playlist
    }

    fun dismiss() {
        song = null
    }
}

/** Kept across a rotation, so an open menu or tag editor stays open. */
@Composable
fun rememberSongActionsState(): SongActionsState = retain { SongActionsState() }

/**
 * Renders the song long-press menu for [state]; put it once per screen, where it stays composed (not only while the
 * menu is open). Playback, favourites, playlists and Delete (always the last row) are wired via Koin; navigation stays with the caller ([onGoToAlbum] / [onGoToArtist], hidden
 * when null). [extraActions] adds screen-specific rows (e.g. remove from playlist). Confirmations go to
 * [snackbarHostState]. [onSelect] adds a "Select" row that starts multi-select with this song. [whyThis] returns the
 * reason a song was picked, shown as a "Why this?" row when non-null.
 */
@Composable
fun SongActionsHost(
    state: SongActionsState,
    snackbarHostState: SnackbarHostState,
    onGoToAlbum: ((Song) -> Unit)? = null,
    onGoToArtist: ((Song) -> Unit)? = null,
    extraActions: (Song) -> List<SongSheetAction> = { emptyList() },
    onSelect: ((Song) -> Unit)? = null,
    whyThis: (Song) -> String? = { null },
) {
    // Remembered before the early return: they outlive the sheet, or closing it would take "Added to queue" and the
    // delete confirmation down with it.
    val scope = rememberCoroutineScope()
    val deletion = rememberSongDeletion(snackbarHostState)
    val podcastMoves = rememberPodcastMoves(snackbarHostState)
    val song = state.song ?: return
    val selectLabel = androidx.compose.ui.res.stringResource(R.string.home2_select)
    val playback: PlaybackConnection = koinInject()
    val favorites: FavoritesRepository = koinInject()
    val favMap by favorites.favoriteSongs.collectAsStateWithLifecycle(initialValue = null)
    val context = LocalContext.current
    val resources = LocalResources.current
    val haptics = LocalHapticFeedback.current
    fun snack(msg: String) = scope.launch {
        snackbarHostState.currentSnackbarData?.dismiss()
        snackbarHostState.showSnackbar(msg)
    }
    val ratingsRepo: RatingsRepository = koinInject()
    val ratingMap by ratingsRepo.ratings.collectAsStateWithLifecycle(initialValue = emptyMap())
    var ratingOverride by remember(song.id, ratingMap) { mutableStateOf<Int?>(null) }
    // "Start a similar-energy queue" (D-108): needs the song's analysis, which the background scan fills while charging.
    val library: LibraryRepository = koinInject()
    val settingsRepo: de.yurtemre.sonora.shared.settings.SettingsRepository = koinInject()
    val moodReady = MoodQueue.canSeed(song)
    val moodAction = SongSheetAction(
        label = resources.getString(R.string.mood_queue_action),
        icon = Icons.Rounded.Bolt,
        enabled = moodReady,
        supporting = if (moodReady) null else resources.getString(R.string.mood_queue_unavailable),
    ) {
        // The sheet is gone by the time this runs, so the work (and its snackbar) must outlive the host's scope.
        scope.launch(NonCancellable) {
            suspend fun say(msg: String) {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(msg)
            }
            if (!moodReady) return@launch say(resources.getString(R.string.mood_queue_unavailable))
            val queue = MoodQueue.build(song, library.songs.first())
            if (queue.size < 2) return@launch say(resources.getString(R.string.mood_queue_empty))
            if (playback.ranNow { playSong(queue.first(), queue) }) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                say(resources.getString(R.string.mood_queue_started, queue.size))
            }
        }
    }
    // Analyse this one song now (D-171). A track of a CUE sheet has no analysis of its own.
    val songAnalysis: PlayingSongAnalysis = koinInject()
    val analysing by songAnalysis.analysing.collectAsStateWithLifecycle()
    val analyseAction = if (song.id < 0) null else {
        val busy = analysing == song.filePath
        SongSheetAction(
            label = resources.getString(if (song.analysis.isDone) R.string.analysis_song_again else R.string.analysis_song),
            icon = Icons.Rounded.GraphicEq,
            enabled = !busy,
            supporting = if (busy) resources.getString(R.string.analysis_song_busy) else null,
        ) {
            if (busy) return@SongSheetAction
            val result = songAnalysis.analyseNow(song, playing = playback.player.value.currentSong?.filePath == song.filePath)
            scope.launch(NonCancellable) {
                val started = snack(resources.getString(R.string.analysis_song_started, song.title))
                val text = if (result.await()) R.string.analysis_song_done else R.string.analysis_song_failed
                started.cancel()
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(resources.getString(text, song.title))
            }
        }
    }
    val hideAction = SongSheetAction(
        label = resources.getString(R.string.hide_song_action),
        icon = Icons.Rounded.VisibilityOff,
    ) {
        scope.launch(NonCancellable) {
            // Out of the queue first: the library no longer knows a hidden song, and Now Playing would close while it plays.
            val fromQueue = playback.takeOutOfQueue(setOf(song.filePath))
            fromQueue.await()
            settingsRepo.hideSong(song.filePath)
            snackbarHostState.currentSnackbarData?.dismiss()
            val res = snackbarHostState.showSnackbar(
                message = resources.getString(R.string.hide_song_snack, song.title),
                actionLabel = resources.getString(R.string.hide_song_undo),
                duration = androidx.compose.material3.SnackbarDuration.Short,
            )
            if (res == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                settingsRepo.unhideSong(song.filePath)
                fromQueue.undo { it }
            }
        }
    }
    val podcastAction = podcastMoves.target(listOf(song))?.let { toPodcasts ->
        SongSheetAction(
            label = resources.getString(if (toPodcasts) R.string.podcasts_move_here else R.string.podcasts_move_to_library),
            icon = if (toPodcasts) Icons.Rounded.Podcasts else Icons.Rounded.LibraryMusic,
            supporting = resources.getString(if (toPodcasts) R.string.podcasts_move_here_hint else R.string.podcasts_move_to_library_hint),
        ) { podcastMoves.move(listOf(song), toPodcasts) }
    }
    val cs = MaterialTheme.colorScheme
    val brand = resources.getString(R.string.app_title)
    val sleeveCardAction = SongSheetAction(
        label = resources.getString(R.string.sleeve_card_share_action),
        icon = Icons.Rounded.Image,
    ) {
        val ext = song.filePath.substringAfterLast('.', "").uppercase()
        val meta = listOfNotNull(
            ext.takeIf { it.isNotEmpty() },
            song.year?.takeIf { it > 0 }?.toString(),
            DurationFormat.position(song.durationMs),
        ).joinToString(" · ")
        val card = SleeveCardContent(
            title = song.title,
            artist = song.artist,
            album = song.album,
            metaLine = meta,
            artworkPath = song.artworkPath,
        )
        val style = SleeveCardStyle(
            background = cs.surfaceContainerHigh.toArgb(),
            surface = cs.surfaceContainerHighest.toArgb(),
            foreground = cs.onSurface.toArgb(),
            accent = cs.onSurfaceVariant.toArgb(),
            brand = brand,
        )
        scope.launch(NonCancellable) {
            val ok = withContext(Dispatchers.IO) { SleeveCardShare.share(context, card, style) }
            if (!ok) {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(resources.getString(R.string.sleeve_card_share_failed))
            }
        }
    }
    // Optimistic favourite state; resynced when the repository emits.
    var favOverride by remember(song.id, favMap) { mutableStateOf<Boolean?>(null) }
    val isFavorite = favOverride ?: favMap?.containsKey(song.id) ?: song.isFavorite

    when (state.mode) {
        SongActionsState.Mode.Actions -> SongActionsSheet(
            song = song,
            isFavorite = isFavorite,
            onDismiss = state::dismiss,
            onPlayNext = {
                if (playback.ranNow { playNext(listOf(song)) }) {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    snack(resources.getString(R.string.sheets_actions_snack_play_next, song.title))
                }
            },
            onAddToQueue = {
                if (playback.ranNow { addToQueue(listOf(song)) }) {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    snack(resources.getString(R.string.sheets_actions_snack_queued, song.title))
                }
            },
            onAddToPlaylist = { state.mode = SongActionsState.Mode.Playlist },
            onToggleFavorite = {
                val next = !isFavorite
                favOverride = next
                haptics.performHapticFeedback(if (next) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                scope.launch(NonCancellable) { favorites.setSongsFavorite(mapOf(song.id to song.filePath), next) }
                snack(resources.getString(if (next) R.string.sheets_actions_snack_favorited else R.string.sheets_actions_snack_unfavorited))
            },
            onInfo = { state.mode = SongActionsState.Mode.Info },
            onEditTags = { state.mode = SongActionsState.Mode.Edit },
            onShare = {
                if (!ShareHelper.share(context, listOf(ShareHelper.Item(song.filePath, song.id.takeIf { it > 0 })))) {
                    snack(resources.getString(R.string.sheets_info_share_failed))
                }
            },
            onGoToAlbum = onGoToAlbum?.let { { it(song) } },
            onGoToArtist = onGoToArtist?.let { { it(song) } },
            whyThis = whyThis(song),
            rating = ratingOverride ?: ratingMap[song.id] ?: 0,
            onRate = { stars ->
                ratingOverride = stars
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                scope.launch(NonCancellable) { ratingsRepo.setRating(song.id, song.filePath, stars) }
            },
            extraActions = onSelect?.let { sel ->
                listOf(SongSheetAction(selectLabel, androidx.compose.material.icons.Icons.Rounded.CheckCircle) { sel(song) })
            }.orEmpty() + moodAction + listOfNotNull(analyseAction) + sleeveCardAction + listOfNotNull(podcastAction) + hideAction + extraActions(song) + deletion.action(song),
        )
        SongActionsState.Mode.Playlist -> PlaylistSelectorSheetHost(
            songIds = listOf(song.id),
            onDismiss = state::dismiss,
            onMessage = { snack(it) },
        )
        SongActionsState.Mode.Info -> SongInfoSheet(song, onDismiss = state::dismiss)
        SongActionsState.Mode.Edit -> TagEditorSheet(
            song = song,
            onDismiss = state::dismiss,
            onSaved = { snack(resources.getString(R.string.tag_edit_saved)) },
        )
    }
}

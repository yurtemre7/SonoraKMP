package de.yurtemre.sonora.playback

import android.content.ContentUris
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import de.yurtemre.sonora.shared.audio.Gain
import de.yurtemre.sonora.shared.audio.GainMath
import de.yurtemre.sonora.shared.model.QueueState
import de.yurtemre.sonora.shared.model.RepeatMode
import de.yurtemre.sonora.shared.model.ReplayGainInfo
import de.yurtemre.sonora.shared.model.ReplayGainMode
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.queue.NavAction
import de.yurtemre.sonora.shared.queue.Navigation
import de.yurtemre.sonora.shared.queue.currentEntry
import de.yurtemre.sonora.shared.queue.next
import de.yurtemre.sonora.shared.queue.onTrackEnded
import de.yurtemre.sonora.shared.queue.previous
import de.yurtemre.sonora.shared.queue.withSongIds
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bridges the shared [QueueState] with ExoPlayer's playlist through a sliding window (PLAY-02..08,
 * audit/playback §2.2): 10 behind / 30 ahead, append 20 when < 10 ahead, prepend 15 when < 5 behind,
 * never trimmed. Repeat-all loads the whole queue (up to [WHOLE_QUEUE_MAX] songs) so ExoPlayer's REPEAT_MODE_ALL wraps
 * gaplessly.
 * All calls on the player's application thread.
 */
@OptIn(UnstableApi::class)
class QueueController(
    private val player: SonoraForwardingPlayer,
    private val scope: CoroutineScope,
    /** Batch song lookup (repository); missing ids are skipped as unplayable. */
    private val songs: suspend (List<Long>) -> Map<Long, Song>,
    private val displayTitle: (Song) -> String = { it.title },
    /** Artist line for the media session, notification, widget and tile; the service localizes the unknown placeholder. */
    private val displayArtist: (Song) -> String = { it.artist },
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : QueueNavigator {

    private val _state = MutableStateFlow(QueueState())
    val state: StateFlow<QueueState> = _state.asStateFlow()

    /** The newest requested queue, set at once by [setQueue] / [applyEdit]; null once it has been applied. */
    private var requested: QueueState? = null

    /**
     * The queue as the next edit must start from: a request still being built into the player counts. [state] only
     * changes after that async build, so two quick edits computed from [state] would drop the first one.
     */
    val latestState: QueueState get() = requested ?: _state.value

    /**
     * The pending request is an edit that keeps the playing entry (not an explicit track choice). While it is being
     * built, playback may move on by itself; [syncCurrentFromPlayer] then moves [requested]'s current entry along,
     * so the next edit does not reload the song that was playing before.
     */
    private var requestedFollowsPlayer = false

    /** A repeat mode restored while a build is pending; that build applies it when it commits. */
    private var repeatOverride: RepeatMode? = null

    /** Fired after the current index and ReplayGain are applied (stats, persistence, widget). */
    var onCurrentChanged: ((QueueState) -> Unit)? = null

    var replayGainMode: ReplayGainMode = ReplayGainMode.Off
        set(value) { field = value; refreshGains() }

    /** User preamp in dB (clamped by [GainMath.compose]); applied together with ReplayGain by the gain stage. */
    var preampDb: Double = 0.0
        set(value) { field = value; refreshGains() }

    /**
     * Gain stage schedule (see [GainSchedule]); null in tests without an audio chain. Set before the first queue is
     * loaded; the per-period map is rebuilt in [Player.Listener.onTimelineChanged].
     */
    var gains: GainSchedule? = null
        set(value) { field = value; refreshGains() }

    private var windowStart = 0
    private var windowEnd = 0
    private var editing = false
    private var token = 0L
    private val songCache = HashMap<Long, Song>()

    /** Every renumbering so far ([onSongIdsChanged]); a build that began before one applies it when it commits. */
    private val renumberings = mutableListOf<Map<Long, Long>>()

    private val listener = object : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) = rebuildGainMap(timeline)

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (mediaItem == null) return
            syncCurrentFromPlayer(slide = !editing)
        }
    }

    init {
        player.navigator = this
        player.wrappedPlayer.addListener(listener) // added before the session's listener → runs first
    }

    fun release() = player.wrappedPlayer.removeListener(listener)

    /** Replaces the queue and loads a window around its current entry. */
    fun setQueue(newState: QueueState, startPositionMs: Long = 0, playWhenReady: Boolean = true): Job {
        val t = ++token
        requested = newState
        requestedFollowsPlayer = false // an explicit queue/track choice: the player's progress must not rewrite it
        repeatOverride = null // this request carries its own repeat mode
        val seen = renumberings.size
        return scope.launch {
            val idx = newState.currentIndex.coerceIn(0, (newState.entries.size - 1).coerceAtLeast(0))
            // Always start from the small window so playback begins at once; repeat-all gets the rest afterwards.
            val start = (idx - PREPEND).coerceAtLeast(0)
            val end = (idx + APPEND).coerceAtMost(newState.entries.size)
            val items = buildItems(newState, start, end)
            if (t != token) return@launch // a newer request superseded this one
            val repeat = repeatOverride ?: newState.repeat
            repeatOverride = null
            _state.value = newState.renumberedSince(seen).copy(currentIndex = if (newState.entries.isEmpty()) -1 else idx, repeat = repeat)
            requested = null
            windowStart = start; windowEnd = end
            editing = true
            if (items.isEmpty()) player.wrappedPlayer.clearMediaItems()
            else player.wrappedPlayer.setMediaItems(items, idx - start, startPositionMs)
            applyModes()
            player.wrappedPlayer.prepare()
            editing = false
            applyReplayGain()
            onCurrentChanged?.invoke(_state.value)
            if (playWhenReady && items.isNotEmpty()) player.play()
            if (_state.value.isLoadedWhole) scope.launch { fillWholeQueue(t) } // not part of the returned job
        }
    }

    /**
     * Repeat-all needs the whole queue in ExoPlayer for a gapless wrap. Loaded in the background after the
     * window is playing; a concurrent [slideWindow] just moves the edge this continues from.
     */
    private suspend fun fillWholeQueue(t: Long) {
        while (true) {
            val s = _state.value
            val from = windowEnd
            if (from >= s.entries.size) break
            val items = buildItems(s, from, s.entries.size)
            if (t != token) return
            if (windowEnd != from) continue
            editing = true; player.wrappedPlayer.addMediaItems(items); editing = false
            windowEnd = s.entries.size
        }
        while (true) {
            val s = _state.value
            val to = windowStart
            if (to <= 0) break
            val items = buildItems(s, 0, to)
            if (t != token) return
            if (windowStart != to) continue
            editing = true; player.wrappedPlayer.addMediaItems(0, items); editing = false
            windowStart = 0
        }
    }

    /**
     * Mirrors an edit (play next, add, remove, move, shuffle, repeat) into the native playlist.
     * If the current entry is unchanged it stays loaded (no gap); everything around it is replaced.
     */
    fun applyEdit(newState: QueueState) {
        val old = _state.value
        val cur = newState.currentEntry
        if (cur == null || cur.uid != old.currentEntry?.uid || player.wrappedPlayer.mediaItemCount == 0) {
            setQueue(newState, if (cur?.uid == old.currentEntry?.uid) player.currentPosition else 0, player.playWhenReady)
            return
        }
        val t = ++token
        requested = newState
        requestedFollowsPlayer = true // keeps the playing entry; see [requestedFollowsPlayer]
        repeatOverride = null // this request carries its own repeat mode: it was built from [latestState]
        val seen = renumberings.size
        scope.launch {
            var idx = newState.currentIndex
            var start = 0
            var end = 0
            var before = emptyList<MediaItem>()
            var after = emptyList<MediaItem>()
            while (true) {
                start = (idx - PREPEND).coerceAtLeast(0)
                end = (idx + APPEND).coerceAtMost(newState.entries.size)
                if (newState.isLoadedWhole) { start = 0; end = newState.entries.size }
                before = buildItems(newState, start, idx)
                after = buildItems(newState, idx + 1, end)
                if (t != token) return@launch
                // The player may have moved on while the items were built (auto-advance, skip). Split around the
                // entry that plays now, or the old suffix would be appended behind it and that song would play twice.
                val live = liveIndexIn(newState)
                if (live == null) {
                    // The entry that plays now is not part of the edited queue (the edit removed it): load the
                    // edited queue instead. [requested] keeps a repeat mode restored while this edit was built.
                    setQueue(requested ?: newState, playWhenReady = player.playWhenReady)
                    return@launch
                }
                if (live == idx) break
                idx = live
            }
            val p = player.wrappedPlayer
            editing = true
            val native = p.currentMediaItemIndex
            p.removeMediaItems(native + 1, p.mediaItemCount)
            p.removeMediaItems(0, native)
            p.addMediaItems(0, before)
            p.addMediaItems(after)
            val repeat = repeatOverride ?: newState.repeat
            repeatOverride = null
            windowStart = start; windowEnd = end
            _state.value = newState.renumberedSince(seen).copy(currentIndex = idx, repeat = repeat)
            applyModes()
            editing = false
            requested = null
            syncCurrentFromPlayer(slide = false) // a transition during the edit still updates item + gain
            // Repeat-all restored mid-build: the window built for another mode still has to grow to the whole queue.
            if (_state.value.isLoadedWhole && (windowStart > 0 || windowEnd < newState.entries.size)) {
                scope.launch { fillWholeQueue(t) }
            }
        }
    }

    /**
     * Repeat-all goes round without a gap when ExoPlayer has every song. A huge queue stays a window instead: each change
     * of the player's list goes through all of its songs, here and in Media3. It goes round in [onEnded] / [skipNext].
     */
    private val QueueState.isLoadedWhole: Boolean get() = repeat == RepeatMode.All && entries.size <= WHOLE_QUEUE_MAX

    /** Repeat for ExoPlayer, and both modes for the controllers. With only a part of the queue it must not go round that part. */
    private fun applyModes() {
        val s = _state.value
        player.wrappedPlayer.repeatMode = if (s.repeat == RepeatMode.All && !s.isLoadedWhole) Player.REPEAT_MODE_OFF else s.repeat.toPlayer()
        player.publishModes(s.isShuffled, s.repeat.toPlayer())
    }

    /** Index in [s] of the entry the player is playing now, or null when that is unknown or not part of [s]. */
    private fun liveIndexIn(s: QueueState): Int? {
        val uid = player.wrappedPlayer.currentMediaItem?.mediaId?.removePrefix(ID_PREFIX)?.toLongOrNull() ?: return null
        return s.entries.indexOfFirst { it.uid == uid }.takeIf { it >= 0 }
    }

    /** Applies the persisted repeat mode (service start); no reload, the queue is otherwise untouched. */
    fun restoreRepeat(mode: RepeatMode) {
        if (requested != null) {
            // A build is pending and will write its own repeat mode when it commits: hand it this one instead.
            repeatOverride = mode
            requested = requested?.copy(repeat = mode)
            return
        }
        if (_state.value.repeat == mode) return
        _state.value = _state.value.copy(repeat = mode)
        applyModes()
        if (_state.value.isLoadedWhole && (windowStart > 0 || windowEnd < _state.value.entries.size)) {
            val t = token
            scope.launch { fillWholeQueue(t) }
        }
    }

    override fun skipNext() = navigate(_state.value.next())
    override fun skipPrevious(positionMs: Long) = navigate(_state.value.previous(positionMs))

    /** Natural end with repeat off at the last item (ExoPlayer reached STATE_ENDED). */
    fun onEnded() = navigate(_state.value.onTrackEnded())

    private fun navigate(nav: Navigation?) {
        when (val a = nav?.action) {
            null, NavAction.Completed -> Unit
            NavAction.Restart -> player.wrappedPlayer.seekTo(0)
            is NavAction.MoveTo -> {
                if (a.index in windowStart until windowEnd) {
                    player.wrappedPlayer.seekTo(a.index - windowStart, 0)
                } else {
                    setQueue(nav.state, 0, player.playWhenReady)
                }
            }
        }
    }

    private fun syncCurrentFromPlayer(slide: Boolean) {
        val p = player.wrappedPlayer
        val native = p.currentMediaItemIndex
        val uid = p.currentMediaItem?.mediaId?.removePrefix(ID_PREFIX)?.toLongOrNull() ?: return
        val s = _state.value
        val global = (windowStart + native).takeIf { s.entries.getOrNull(it)?.uid == uid }
            ?: s.entries.indexOfFirst { it.uid == uid }.takeIf { it >= 0 } ?: return
        if (global != s.currentIndex) _state.value = s.copy(currentIndex = global)
        if (requestedFollowsPlayer) {
            requested?.let { r ->
                val i = r.entries.indexOfFirst { it.uid == uid }
                if (i >= 0 && i != r.currentIndex) requested = r.copy(currentIndex = i)
            }
        }
        applyReplayGain() // before the session broadcasts the transition
        onCurrentChanged?.invoke(_state.value)
        if (slide) slideWindow(native)
    }

    private fun slideWindow(native: Int) {
        val s = _state.value
        val count = player.wrappedPlayer.mediaItemCount
        val ahead = count - 1 - native
        val total = s.entries.size
        if (ahead < SLIDE_AHEAD && windowEnd < total) {
            val from = windowEnd; val to = (windowEnd + APPEND_STEP).coerceAtMost(total)
            val t = token
            scope.launch {
                val items = buildItems(s, from, to)
                if (t != token || windowEnd != from) return@launch
                editing = true; player.wrappedPlayer.addMediaItems(items); editing = false
                windowEnd = to
            }
        }
        if (native < SLIDE_BEHIND && windowStart > 0) {
            val to = windowStart; val from = (windowStart - PREPEND_STEP).coerceAtLeast(0)
            val t = token
            scope.launch {
                val items = buildItems(s, from, to)
                if (t != token || windowStart != to) return@launch
                editing = true; player.wrappedPlayer.addMediaItems(0, items); editing = false
                windowStart = from
            }
        }
    }

    /**
     * Player-level gain for the current entry (ramped). The renderer switches the next track's gain at the exact
     * boundary on its own; this covers the item transition, new queues, mode/preamp changes, and renderers without
     * the boundary hook. It must not run on timeline changes: the renderer may already be feeding the next track.
     */
    private fun applyReplayGain() {
        gains?.setCurrent(GainMath.compose(currentSong()?.replayGain, replayGainMode, preampDb))
    }

    private fun currentSong(): Song? = _state.value.currentEntry?.let { songCache[it.songId] }

    /** Gain the gain stage would apply to [item] right now (ReplayGain mode and preamp); used by the crossfade tail player. */
    fun gainFor(item: MediaItem): Gain = GainMath.compose(replayGainOf(item), replayGainMode, preampDb)

    private fun refreshGains() {
        if (gains == null) return
        rebuildGainMap(player.wrappedPlayer.currentTimeline)
        applyReplayGain()
    }

    /** Rebuilds `periodUid -> Gain` for every window from the ReplayGain tags carried in the item extras. */
    private fun rebuildGainMap(timeline: Timeline) {
        val schedule = gains ?: return
        val window = Timeline.Window()
        val period = Timeline.Period()
        val map = HashMap<Any, Gain>()
        for (i in 0 until timeline.windowCount) {
            timeline.getWindow(i, window)
            val uid = timeline.getPeriod(window.firstPeriodIndex, period, true).uid ?: continue
            map[uid] = GainMath.compose(replayGainOf(window.mediaItem), replayGainMode, preampDb)
        }
        schedule.replace(map)
    }

    private fun replayGainOf(item: MediaItem): ReplayGainInfo? {
        val extras = item.mediaMetadata.extras ?: return null
        fun value(key: String): Double? = if (extras.containsKey(key)) extras.getDouble(key) else null
        val info = ReplayGainInfo(value("rg_track_gain"), value("rg_album_gain"), value("rg_track_peak"), value("rg_album_peak"))
        return info.takeIf { it.trackGain != null || it.albumGain != null }
    }

    /** Builds items for logical range [from, to); every entry gets an item (missing songs → placeholder). */
    private suspend fun buildItems(s: QueueState, from: Int, to: Int): List<MediaItem> {
        if (from >= to) return emptyList()
        val slice = s.entries.subList(from, to)
        val missing = slice.map { it.songId }.filter { it !in songCache }.distinct()
        if (missing.isNotEmpty()) songCache.putAll(songs(missing))
        // The cache is only touched on the player thread: concurrent builds write it, so the IO block below must
        // not read it. It gets the resolved songs instead.
        val resolved = slice.map { it to songCache[it.songId] }
        return withContext(io) {
            resolved.map { (e, song) ->
                song?.let { toMediaItem(e.uid, it, s.playlistContext) } ?: missingItem(e.uid)
            }
        }
    }

    /**
     * Re-reads [ids] into the song cache (their cue points changed). Items already in the player keep their clip; the
     * new one applies the next time the song is loaded into the queue (a tap, a queue edit that rebuilds it).
     */
    fun refreshSongs(ids: Set<Long>) {
        val known = ids.filter { it in songCache }
        if (known.isEmpty()) return
        scope.launch {
            val fresh = songs(known)
            known.forEach { songCache.remove(it) } // no suspension between remove and put: nothing sees the gap
            songCache.putAll(fresh)
        }
    }

    /**
     * LIB-23: the library changed ([index]: id to song). Songs of the queue whose tags, file or loudness are different
     * now are read again, and so are their items in the player. The song that plays is not interrupted.
     */
    suspend fun onLibraryChanged(index: Map<Long, Song>) {
        val paths by lazy(LazyThreadSafetyMode.NONE) { index.values.mapTo(HashSet()) { it.filePath } }
        val stale = songCache.values.filter { old ->
            val now = index[old.id] ?: return@filter false // hidden or gone: the queue keeps what it knows
            // Another path is a moved file, unless the old one lives on under a new id: that is [onSongIdsChanged]'s.
            old.copy(clipStartMs = null, clipEndMs = null) != now.copy(clipStartMs = null, clipEndMs = null) &&
                (old.filePath == now.filePath || old.filePath !in paths)
        }.map { it.id }.toSet()
        if (stale.isEmpty()) return
        val seen = renumberings.size
        val fresh = songs(stale.toList())
        if (renumberings.size != seen) return // the ids mean other songs by now
        val gainBefore = currentSong()?.replayGain
        songCache.putAll(fresh)
        // Only then: the renderer may already be feeding the next song (see [applyReplayGain]).
        if (currentSong()?.replayGain != gainBefore) applyReplayGain()
        val s = _state.value
        val affected = s.entries.filter { it.songId in stale }.mapNotNull { e -> songCache[e.songId]?.let { e.uid to it } }
        val items = withContext(io) { affected.associate { (uid, song) -> uid to toMediaItem(uid, song, s.playlistContext) } }
        updateLoadedItems(items)
    }

    /** Swaps loaded items for [fresh] ones (by entry uid) without touching what plays. */
    private fun updateLoadedItems(fresh: Map<Long, MediaItem>) {
        val p = player.wrappedPlayer
        val current = p.currentMediaItemIndex
        val loaded = List(p.mediaItemCount) { p.getMediaItemAt(it) }
        val changes = loaded.mapIndexedNotNull { i, old ->
            val new = fresh[old.mediaId.removePrefix(ID_PREFIX).toLongOrNull()] ?: return@mapIndexedNotNull null
            if (new == old && replayGainOf(new) == replayGainOf(old)) null else i to new
        }.toMap()
        val (sameSound, otherSound) = changes.keys.partition { i ->
            val old = loaded[i]
            val new = changes.getValue(i)
            old.localConfiguration?.uri == new.localConfiguration?.uri && old.clippingConfiguration == new.clippingConfiguration
        }
        editing = true
        // ExoPlayer updates items in place while only their description differs. One call for all of them: each call
        // builds the whole timeline again, and with repeat-all that can be thousands of songs.
        if (sameSound.isNotEmpty()) {
            val same = sameSound.toSet()
            val from = same.min()
            val to = same.max() + 1
            p.replaceMediaItems(from, to, (from until to).map { if (it in same) changes.getValue(it) else loaded[it] })
        }
        // A moved file has to be loaded anew. Not the one that plays: it is open and plays on from the old place.
        val runs = mutableListOf<IntRange>()
        otherSound.filter { it != current }.sorted().forEach { i ->
            if (runs.lastOrNull()?.last == i - 1) runs[runs.lastIndex] = runs.last().first..i else runs += i..i
        }
        runs.forEach { run -> p.replaceMediaItems(run.first, run.last + 1, run.map(changes::getValue)) }
        editing = false
    }

    /**
     * The library gave songs other ids ([changes], old to new; D-136): the queue keeps its songs. Nothing changes in the
     * player, whose items name queue entries, not songs.
     */
    fun onSongIdsChanged(changes: Map<Long, Long>) {
        renumberings += changes
        val cached = songCache.values.toList()
        songCache.clear()
        cached.forEach { song -> (changes[song.id] ?: song.id).let { songCache[it] = song.copy(id = it) } }
        requested = requested?.withSongIds(changes)
        _state.value = _state.value.withSongIds(changes)
    }

    private fun QueueState.renumberedSince(seen: Int): QueueState =
        renumberings.drop(seen).fold(this) { state, changes -> state.withSongIds(changes) }

    /** Cached song for a song id (loaded by the last window build). */
    fun cachedSong(songId: Long): Song? = songCache[songId]

    /**
     * Keeps the place of a song that left the library. It needs a URI (the player throws on an item without one), and
     * this one never exists: reaching it is a "file not found" error, which the service skips.
     */
    private fun missingItem(uid: Long): MediaItem =
        MediaItem.Builder().setMediaId("$ID_PREFIX$uid").setUri(Uri.fromFile(File(MISSING_SONG_PATH))).build()

    private fun toMediaItem(uid: Long, song: Song, playlistId: String?): MediaItem =
        mediaItemFor(uid, song, playlistId, displayTitle(song), displayArtist(song))

    private fun RepeatMode.toPlayer() = when (this) {
        RepeatMode.Off -> Player.REPEAT_MODE_OFF
        RepeatMode.All -> Player.REPEAT_MODE_ALL
        RepeatMode.One -> Player.REPEAT_MODE_ONE
    }

    companion object {
        const val ID_PREFIX = "q:"
        private const val MISSING_SONG_PATH = "/sonora/missing-song"

        /**
         * Whether a queue item plays from the song's file path (true) or from the MediaStore content URI of its id.
         * Virtual CUE tracks have negative ids that MediaStore does not know, so they always use the file of their
         * album image (D-82 cue clipping then selects the track's range); ids of 0 or less never reach MediaStore.
         */
        internal fun usesFileUri(fileReadable: Boolean, songId: Long): Boolean = fileReadable || songId <= 0
        /** Builds the player item for one queue entry (extracted from [toMediaItem] so it can be unit tested). */
        internal fun mediaItemFor(uid: Long, song: Song, playlistId: String?, title: String, artist: String = song.artist): MediaItem {
            // Folder-scan songs also have positive ids, so only fall back to MediaStore when the file is unreadable.
            val file = File(song.filePath)
            val uri = if (usesFileUri(file.canRead(), song.id)) Uri.fromFile(file)
            else ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.id)
            val art = song.artworkPath?.let(::File)?.takeIf { it.isFile }
            val extras = Bundle().apply {
                playlistId?.let { putString(ListenStatsRecorder.EXTRA_PLAYLIST_ID, it) }
                song.replayGain?.let { rg ->
                    rg.trackGain?.let { putDouble("rg_track_gain", it) }
                    rg.albumGain?.let { putDouble("rg_album_gain", it) }
                    rg.trackPeak?.let { putDouble("rg_track_peak", it) }
                    rg.albumPeak?.let { putDouble("rg_album_peak", it) }
                }
            }
            val meta = MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(song.album)
                .setDurationMs(song.playbackDurationMs)
                .setTrackNumber(song.trackNumber)
                .setGenre(song.genre)
                .setRecordingYear(song.year)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setExtras(extras)
                .apply {
                    // URI only: Media3's bitmap loader fetches on demand (bytes for a whole repeat-all queue would blow memory).
                    if (art != null) setArtworkUri(Uri.fromFile(art))
                }
                .build()
            val item = MediaItem.Builder().setMediaId("$ID_PREFIX$uid").setUri(uri).setMediaMetadata(meta)
            // User cue points (D-82): the player then reports positions, duration and transitions relative to the clip,
            // so the seek bar and stats need no special case.
            if (song.clipStartMs != null || song.clipEndMs != null) {
                item.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(song.clipStartMs ?: 0L)
                        .apply { song.clipEndMs?.let { setEndPositionMs(it) } }
                        .build(),
                )
            }
            return item.build()
        }

        const val PREPEND = 10
        /** The longest queue that repeat-all loads as a whole. */
        const val WHOLE_QUEUE_MAX = 500
        const val APPEND = 30
        const val SLIDE_AHEAD = 10
        const val SLIDE_BEHIND = 5
        const val APPEND_STEP = 20
        const val PREPEND_STEP = 15
    }
}

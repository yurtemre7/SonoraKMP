package de.yurtemre.sonora.jam

import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.PlayerUiState
import de.yurtemre.sonora.shared.jam.ClockSync
import de.yurtemre.sonora.shared.jam.CommonGround
import de.yurtemre.sonora.shared.jam.FETCH_CHUNK_BYTES
import de.yurtemre.sonora.shared.jam.JamAction
import de.yurtemre.sonora.shared.jam.JamCommonHashes
import de.yurtemre.sonora.shared.jam.JamCommonResult
import de.yurtemre.sonora.shared.jam.JamControl
import de.yurtemre.sonora.shared.jam.JamEnd
import de.yurtemre.sonora.shared.jam.JamError
import de.yurtemre.sonora.shared.jam.JamException
import de.yurtemre.sonora.shared.jam.JamFetchChunk
import de.yurtemre.sonora.shared.jam.JamFetchError
import de.yurtemre.sonora.shared.jam.JamFetchRequest
import de.yurtemre.sonora.shared.jam.JamFrame
import de.yurtemre.sonora.shared.jam.JamRecap
import de.yurtemre.sonora.shared.jam.JamRecapTracker
import de.yurtemre.sonora.shared.jam.JamServer
import de.yurtemre.sonora.shared.jam.JamSong
import de.yurtemre.sonora.shared.jam.JamState
import de.yurtemre.sonora.shared.jam.JamStateFrame
import de.yurtemre.sonora.shared.jam.MAX_ADD_BATCH
import de.yurtemre.sonora.shared.jam.MAX_JAM_QUEUE
import de.yurtemre.sonora.shared.jam.jamAddRequests
import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One guest's time in a Jam: the connection, its failures and the guest's requests. The host's states go to
 * [JamGuestPlayer] (sync rules) once the clock offset is known. A host-driven song change is a queue load, never a
 * local skip, so it is not counted as a skip; the guest's own [request] of Next is.
 *
 * A dropped connection is retried for [JamServer.RECONNECT_WINDOW_MS] while the current song plays on (nothing
 * after it); if the host is gone, ended the Jam, kicked this guest or the network changed, the current song plays to
 * its end, then the guest's own queue comes back and the state is [JamUiState.Ended].
 */
internal class JamGuestSession(
    private val scope: CoroutineScope,
    private val playback: PlaybackConnection,
    private val env: JamEnvironment,
    private val target: JamRejoin,
    private val name: String,
    private var link: JamGuestLink,
    private val publish: (JamUiState) -> Unit,
    /** The player was closed mid-Jam: the controller leaves the Jam. */
    private val onLocalClose: () -> Unit = {},
) {
    private val library = JamLibrary(env.library)
    private val player = JamGuestPlayer(scope, playback, env, library) { link.clock }
    private val mirror get() = player.mirror
    private var state: JamState? = null
    private var sync = JamSyncState.Syncing
    private var closeWatch: Job? = null
    private var systemPauseWatch: Job? = null
    private var clockJob: Job? = null
    private var clockJobFor: ClockSync? = null
    private var job: Job? = null
    /** Set when this side ends the connection on purpose (the network changed). */
    private var closing: JamEndReason? = null
    private var left = false
    /** Common ground (D-97), this Jam only: whether the user opted in, the salt the list was sent under, the results. */
    private var commonWanted = false
    private var commonSentSalt: String? = null
    /** Hashes this library for [commonJobSalt]; both are only set while the list is on its way. */
    private var commonJob: Job? = null
    private var commonJobSalt: String? = null
    private var commonLocal: Map<String, Song> = emptyMap()
    private var commonResult: Set<String> = emptySet()
    private var commonParticipants = 0
    /** Ephemeral missing-song fetches for this Jam only (cleared on leave/end). */
    private val fetching = HashSet<JamSong>()
    private val fetchFailed = HashSet<JamSong>()
    private val parts = HashMap<JamSong, Part>()

    /** A song that has arrived in part: its file and how many of its [total] pieces are in it. */
    private class Part(val path: String, val received: Int, val total: Int)

    /** Who was there and what played, kept in memory for the recap (never sent anywhere). */
    private val recap = JamRecapTracker(env.nowMs()).also {
        it.person("host", target.hostName, isHost = true)
        it.person("me", name, isYou = true)
    }

    /** The host handed this phone the aux in [s]: it may add and control whatever the host's settings say. */
    private fun hasAux(s: JamState): Boolean = s.auxGuestId != null && s.auxGuestId == link.guestId

    /** The recap as of now. */
    fun recap(): JamRecap = recap.recap(env.nowMs())

    fun start() {
        publishJoined()
        job = scope.launch { run() }
        closeWatch = watchClose()
        systemPauseWatch = watchSystemPause()
    }

    /** The user's play after [JamUiState.Joined.pausedBySystem]: this phone rejoins the host (no request is sent). */
    fun resumeAfterSystemPause() {
        if (left || !player.pausedBySystem) return
        player.resumeFromSystemPause()
        publishJoined()
    }

    /** Leaves at once: the connection closes, the guest's own queue comes back. */
    fun leave() {
        left = true
        job?.cancel()
        cancelCommonJob()
        player.cancel()
        clockJob?.cancel()
        closeWatch?.cancel()
        systemPauseWatch?.cancel()
        link.close()
        mirror.restore()
        clearFetched()
    }

    private fun clearFetched() {
        forgetFetches()
        fetchFailed.clear()
        library.clearFetched()
        env.fetchedSongs.clear()
        env.clearFetchedCache()
    }

    /** Wi-Fi went away or changed: end the connection cleanly (finish the song), offer a rejoin. */
    fun onNetworkLost() {
        if (left || closing != null) return
        closing = JamEndReason.NetworkChanged
        link.close()
    }

    /** Guest transport request; only sent when the host lets guests control. Next counts as this guest's skip. */
    fun request(action: JamAction) {
        val s = state ?: return
        if (!(s.guestsCanControl || hasAux(s)) || left || closing != null || sync == JamSyncState.Ending) return
        if (action == JamAction.Next && s.index < s.queue.lastIndex) {
            val current = playback.player.value.currentSong
            val jamCurrent = s.queue.getOrNull(s.index)?.let(library::match)
            if (current != null && current.id == jamCurrent?.id) scope.launch { env.recordSkip(current.id) }
        }
        link.send(JamControl(action))
    }

    /**
     * Sends [songs] in batches of [MAX_ADD_BATCH] (one request each against the host's rate limit), only as many as
     * fit the Jam queue ([MAX_JAM_QUEUE], as this guest last saw it). Returns how many were sent; stops at the first
     * batch the connection refuses, so the count is exact and the order kept.
     */
    fun requestAdd(songs: List<Song>): Int {
        val s = state ?: return 0
        if (!(s.guestsCanAdd || hasAux(s)) || left || closing != null) return 0
        val room = (MAX_JAM_QUEUE - s.queue.size).coerceAtLeast(0)
        var sent = 0
        for (frame in jamAddRequests(songs.take(room).map { it.toJamSong() })) {
            if (!link.send(frame)) break
            sent += frame.songs.size
        }
        return sent
    }

    /** Opts in or out of Common ground for this Jam; it only has an effect while the host offers it. */
    fun setCommonGround(enabled: Boolean) {
        if (left || commonWanted == enabled) return
        commonWanted = enabled
        syncCommonGround()
        publishJoined()
    }

    /** Asks the host to queue the songs everyone has (as an ordinary add: the host's permissions apply). */
    fun queueCommonGround(): Int = requestAdd(commonSongs())

    private fun commonSongs(): List<Song> = commonResult.mapNotNull { commonLocal[it] }.sortedBy { it.title.lowercase() }

    /**
     * Brings what this phone sent in line with the host's offer and the user's choice: once per salt, only while
     * opted in and offered, the hashes of this library; an empty list when the user opts out again.
     */
    private fun syncCommonGround() {
        val salt = state?.commonSalt?.takeIf(CommonGround::isValidSalt)
        if (salt == null) { // the host does not offer it (any more)
            clearCommonGround()
            return
        }
        if (commonWanted) {
            if (commonSentSalt == salt || commonJobSalt == salt) return
            clearCommonGround() // a new session salt: the old results mean nothing
            commonJobSalt = salt
            commonJob = scope.launch {
                val songs = library.songs()
                val (local, frame) = withContext(env.compute) {
                    CommonGround.index(salt, songs).let { it to JamCommonHashes(it.keys.toList()) }
                }
                commonJobSalt = null
                if (link.send(frame)) {
                    commonLocal = local
                    commonSentSalt = salt
                }
            }
        } else {
            if (commonSentSalt != null) link.send(JamCommonHashes(emptyList()))
            clearCommonGround()
        }
    }

    /** After this, a list that is still being hashed is never sent. */
    private fun cancelCommonJob() {
        commonJob?.cancel()
        commonJobSalt = null
    }

    private fun clearCommonGround() {
        cancelCommonJob()
        commonSentSalt = null
        commonLocal = emptyMap()
        commonResult = emptySet()
        commonParticipants = 0
    }

    private fun onCommonResult(frame: JamCommonResult) {
        if (commonSentSalt == null) return // not opted in: nothing to show
        commonResult = frame.hashes.toSet()
        commonParticipants = frame.participants
        publishJoined()
    }

    // ---- connection ------------------------------------------------------------------------------------------------

    private suspend fun run() {
        while (true) {
            var ended: JamEndReason? = null
            val dropped = try {
                link.frames
                    .takeWhile { frame -> (frame !is JamEnd).also { if (!it) ended = endReason(frame as JamEnd) } }
                    .collect { onFrame(it) }
                false
            } catch (e: JamException) {
                true
            }
            if (!dropped || closing != null) {
                finish(closing ?: ended ?: JamEndReason.HostGone)
                return
            }
            sync = JamSyncState.Reconnecting
            forgetFetches()
            publishJoined()
            player.keepCurrentSongOnly()
            link = reconnect() ?: run {
                finish(closing ?: JamEndReason.HostGone)
                return
            }
            cancelCommonJob()
            commonSentSalt = null // the new connection has not sent its list: the host's next state brings it again
            mirror.untrim() // the cut was for the drop: the host's next state brings the following songs back
            sync = clockState()
            publishJoined()
        }
    }

    private suspend fun reconnect(): JamGuestLink? {
        val droppedAt = env.nowMs()
        while (closing == null && env.nowMs() - droppedAt < JamServer.RECONNECT_WINDOW_MS) {
            try {
                return env.connector.reconnect(target.host, target.port, link, name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: JamException) {
                if (e.error == JamError.ReconnectRefused) return null
            } catch (e: Exception) {
                // Not reachable yet (Wi-Fi coming back): try again.
            }
            delay(RECONNECT_RETRY_MS)
        }
        return null
    }

    /** The current song plays to its end (nothing after it), then the guest's own queue comes back. */
    private suspend fun finish(reason: JamEndReason) {
        cancelCommonJob()
        player.cancel()
        clockJob?.cancel()
        link.close()
        sync = JamSyncState.Ending
        publishJoined()
        if (mirror.active && mirror.view().playing) {
            player.keepCurrentSongOnly()
            playback.player.first { !it.isPlaying && !it.isBuffering }
        }
        mirror.restore()
        clearFetched()
        closeWatch?.cancel()
        systemPauseWatch?.cancel()
        publish(JamUiState.Ended(reason, rejoin = target.takeIf { reason == JamEndReason.NetworkChanged }))
    }

    private fun endReason(end: JamEnd) = when (end.reason) {
        JamServer.REASON_KICKED -> JamEndReason.Kicked
        JamServer.REASON_HOST_ENDED -> JamEndReason.HostEnded
        else -> JamEndReason.HostGone
    }

    private fun clockState() =
        if (synchronized(link.clock) { link.clock.offsetMs() } == null) JamSyncState.Syncing else JamSyncState.InSync

    // ---- missing song fetch ----------------------------------------------------------------------------------------

    /** Requests a missing queue song from the host (only when the host enabled [JamState.allowGuestFetch]). */
    fun requestFetch(song: JamSong): Boolean {
        val s = state ?: return false
        if (!s.allowGuestFetch || left || closing != null || sync == JamSyncState.Ending) return false
        if (library.match(song) != null || song in fetching) return false
        if (!link.send(JamFetchRequest(song))) return false
        fetchFailed.remove(song)
        fetching.add(song)
        publishJoined()
        return true
    }

    /** Pieces come in order and go straight to the file; what nobody asked for, or does not fit, is refused. */
    private suspend fun onFetchChunk(frame: JamFetchChunk) {
        val song = frame.song
        if (left || song !in fetching) return
        val part = parts[song]
        val path = if (
            frame.chunkIndex == (part?.received ?: 0) && frame.totalChunks == (part?.total ?: frame.totalChunks) &&
            frame.dataBase64.length <= MAX_CHUNK_BASE64
        ) {
            env.appendFetched(part?.path, frame.extension, frame.dataBase64)
        } else {
            null
        }
        if (left) {
            env.clearFetchedCache()
            return
        }
        if (path == null) {
            onFetchFailed(song)
            return
        }
        if (frame.chunkIndex + 1 < frame.totalChunks) {
            parts[song] = Part(path, frame.chunkIndex + 1, frame.totalChunks)
            return
        }
        val tempSong = env.fetchedSongs.add { id ->
            Song(id = id, title = song.title, artist = song.artist, album = song.album, durationMs = song.durationMs, filePath = path)
        }
        library.putFetched(song, tempSong)
        parts.remove(song)
        fetching.remove(song)
        fetchFailed.remove(song)
        publishJoined()
        state?.let { latest -> if (sync != JamSyncState.Syncing) player.onState(latest) }
    }

    /** Nothing that was asked for comes any more: the songs can be asked for again. */
    private fun forgetFetches() {
        fetching.clear()
        parts.clear()
    }

    private fun onFetchFailed(song: JamSong) {
        fetching.remove(song)
        parts.remove(song)
        fetchFailed.add(song)
        publishJoined()
    }

    // ---- mirroring -------------------------------------------------------------------------------------------------

    private suspend fun onFrame(frame: JamFrame) {
        when (frame) {
            is JamStateFrame -> onState(frame.state)
            is JamCommonResult -> onCommonResult(frame)
            is JamFetchChunk -> onFetchChunk(frame)
            is JamFetchError -> onFetchFailed(frame.song)
            else -> Unit
        }
    }

    private fun onState(s: JamState) {
        state = s
        if (!s.allowGuestFetch) forgetFetches()
        recap.observe(s)
        syncCommonGround()
        sync = clockState()
        publishJoined()
        if (sync == JamSyncState.Syncing) {
            // Uptime clocks of two phones differ by hours: never plan a start before the first pong is in.
            awaitClock()
            return
        }
        player.onState(s)
    }

    /** Re-plans the latest state as soon as the connection's clock offset is known. */
    private fun awaitClock() {
        val clock = link.clock
        if (clockJob?.isActive == true && clockJobFor === clock) return
        clockJob?.cancel()
        clockJobFor = clock // a reconnect brings a new connection with its own clock
        clockJob = scope.launch {
            while (synchronized(clock) { clock.offsetMs() } == null) delay(CLOCK_POLL_MS)
            state?.let(::onState)
        }
    }

    /**
     * The service reports a pause it made for the audio route ([PlayerUiState.systemPauseId] goes up): latch it in
     * the player. Once paused, the player playing again by itself (resume on connect) ends the latch.
     *
     * A call, a voice message or an assistant takes the audio for a moment and gives it back
     * ([PlayerUiState.interrupted]). Looked at after the pause: when the audio is then lost for good, both change at
     * once, and the guest must stay paused.
     */
    private fun watchSystemPause() = scope.launch {
        var last = playback.player.value.systemPauseId
        var sawPaused = false
        fun systemPause(p: PlayerUiState) {
            if (p.systemPauseId > last) {
                last = p.systemPauseId
                if (mirror.active && !player.pausedBySystem) {
                    player.onSystemPause()
                    sawPaused = !p.isPlaying
                    publishJoined()
                }
                return
            }
            last = p.systemPauseId // a restarted service counts from 0 again
            if (!player.pausedBySystem) return
            if (!p.isPlaying) {
                sawPaused = true
            } else if (sawPaused) {
                player.clearSystemPause()
                publishJoined()
            }
        }
        var interrupted = false
        playback.player.collect { p ->
            systemPause(p)
            if (p.interrupted == interrupted) return@collect
            interrupted = p.interrupted
            // While the connection is down the host's next state brings the guest back instead.
            if (interrupted) player.onInterrupted() else player.onInterruptionOver(connected = sync == JamSyncState.InSync)
        }
    }

    /** "Close" on the player (notification or app) empties the mirrored queue: that leaves the Jam. */
    private fun watchClose() = scope.launch {
        var loaded = false
        playback.queue.collect { q ->
            when {
                !mirror.active -> loaded = false
                q.items.isNotEmpty() -> loaded = true
                loaded -> onLocalClose()
            }
        }
    }

    private fun publishJoined() {
        if (left) return
        val s = state
        publish(
            JamUiState.Joined(
                hostName = target.hostName,
                queue = s?.queue?.map { song ->
                    val available = library.match(song) != null
                    val fState = when {
                        song in fetching -> JamFetchState.Fetching
                        library.isFetched(song) -> JamFetchState.Fetched
                        song in fetchFailed -> JamFetchState.Failed
                        else -> JamFetchState.None
                    }
                    JamQueueItem(song, available, fState)
                }.orEmpty(),
                index = s?.index ?: 0,
                playing = s?.playing ?: false,
                canAdd = s?.let { it.guestsCanAdd || hasAux(it) } ?: false,
                canControl = s?.let { it.guestsCanControl || hasAux(it) } ?: false,
                sync = sync,
                pausedBySystem = player.pausedBySystem,
                speed = s?.speed ?: 1f,
                pitch = s?.pitch ?: 1f,
                hasAux = s?.let(::hasAux) ?: false,
                commonGround = CommonGroundUi(
                    offered = s?.commonSalt != null,
                    enabled = commonWanted,
                    participants = commonParticipants,
                    songs = commonSongs(),
                ),
                allowGuestFetch = s?.allowGuestFetch ?: false,
            ),
        )
    }

    companion object {
        /** Retry pause while reconnecting after a drop. */
        const val RECONNECT_RETRY_MS = 2_000L
        /** How often a state that arrived before the first clock sample is re-checked. */
        const val CLOCK_POLL_MS = 50L
        private const val MAX_CHUNK_BASE64 = (FETCH_CHUNK_BYTES + 2) / 3 * 4
    }
}

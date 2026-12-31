package de.yurtemre.sonora.jam

import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.QueueItemUi
import de.yurtemre.sonora.shared.jam.CommonGround
import de.yurtemre.sonora.shared.jam.CommonGroundRoom
import de.yurtemre.sonora.shared.jam.FETCH_CHUNK_BYTES
import de.yurtemre.sonora.shared.jam.HostAction
import de.yurtemre.sonora.shared.jam.JamAction
import de.yurtemre.sonora.shared.jam.JamCommonResult
import de.yurtemre.sonora.shared.jam.JamEvent
import de.yurtemre.sonora.shared.jam.JamFetchChunk
import de.yurtemre.sonora.shared.jam.JamFetchError
import de.yurtemre.sonora.shared.jam.JamHostState
import de.yurtemre.sonora.shared.jam.JamRecap
import de.yurtemre.sonora.shared.jam.JamRecapTracker
import de.yurtemre.sonora.shared.jam.JamRepeat
import de.yurtemre.sonora.shared.jam.JamSettings
import de.yurtemre.sonora.shared.jam.JamSong
import de.yurtemre.sonora.shared.jam.JamSongMatcher
import de.yurtemre.sonora.shared.jam.JamStateFrame
import de.yurtemre.sonora.shared.jam.apply
import java.io.IOException
import de.yurtemre.sonora.shared.model.RepeatMode
import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * The host's side of a Jam. The host's own player is the truth: its queue and transport changes (debounced, so one
 * user action is one frame) become [HostAction]s on [JamHostState] and are broadcast as a [JamStateFrame]. A guest
 * that joins or reconnects gets the current state on its own. Guest requests pass the reducer's permission rules,
 * then act on the host's player (never recorded as the host's own skip); the resulting change is broadcast like
 * any other. Smart shuffle is the host's own
 * setting: guests only mirror the order.
 */
@OptIn(FlowPreview::class)
internal class JamHostSession(
    private val scope: CoroutineScope,
    private val playback: PlaybackConnection,
    private val env: JamEnvironment,
    private val transport: JamHostTransport,
    private var code: String,
    private val port: Int,
    settings: JamSettings,
    private val publish: (JamUiState) -> Unit,
) {
    private var hostState = JamHostState.initial(settings)
    private var codeExhausted = false
    /** Skip silence on the host ([JamUiState.Hosting.hostSpeedEffectActive]): guests cannot follow it. */
    private var timeEffectActive = false
    /** Common ground (D-97): the host's room while it is opted in, else null; hashes of this library by hash. */
    private var commonRoom: CommonGroundRoom? = null
    private var commonLocal: Map<String, Song> = emptyMap()
    /** The host's choice: the room opens a moment later, once [commonJob] has hashed the library. */
    private var commonWanted = false
    private var commonJob: Job? = null
    /** Finds the songs guests ask for; built once per library list. It keeps no answers: guests can ask for anything. */
    private var matcher = JamSongMatcher(emptyList())
    private var matcherSource: List<Song>? = null
    private val jobs = mutableListOf<Job>()
    /** Per guest: the songs it asked for, the one on its way first, and the coroutine that sends them. */
    private val fetchQueues = HashMap<String, ArrayDeque<JamSong>>()
    private val fetchJobs = HashMap<String, Job>()
    private val fetchSlots = Semaphore(PARALLEL_FETCHES)
    /** Silence the player skipped since the last broadcast (it moves the position like a seek would). */
    private var skippedSilenceMs = 0L
    private var mappedItems: List<QueueItemUi>? = null
    private var mappedSongs: List<JamSong> = emptyList()
    private var advertisement: AutoCloseable? = null
    private var lastBroadcastAtMs = 0L
    private var lastBroadcastUid: Long? = null
    /** Who was there and what played, kept in memory for the recap (never sent anywhere). */
    private val recap = JamRecapTracker(env.nowMs()).also { it.person(HOST_KEY, env.deviceName(), isHost = true, isYou = true) }

    private data class Snapshot(
        val queue: List<JamSong>, val index: Int, val entryUid: Long?, val playing: Boolean, val repeat: JamRepeat,
        val speed: Float, val pitch: Float,
    )

    fun start() {
        // First thing: the mDNS probe and announce take 1-2 s after this call, so nothing may delay it.
        advertisement = runCatching { env.advertise(port, env.deviceName()) }.getOrNull() // manual IP:port still works
        playback.allowSongEffects(settings.songEffects)
        publishUi()
        jobs += scope.launch {
            combine(playback.queue, playback.player, playback.mfx) { q, p, mfx ->
                Snapshot(
                    jamSongs(q.items), q.currentIndex, p.currentEntryUid, p.isPlaying, p.repeat.toJam(),
                    mfx.effectiveSpeed, mfx.effectivePitch,
                )
            }
                .debounce(JamController.HOST_DEBOUNCE_MS)
                .distinctUntilChanged()
                .collect { broadcastState() }
        }
        jobs += scope.launch { transport.events.collect(::onEvent) }
        jobs += scope.launch {
            env.skipSilence
                .distinctUntilChanged()
                .collect {
                    timeEffectActive = it
                    publishUi()
                }
        }
        jobs += scope.launch { watchSeeks() }
        jobs += scope.launch {
            transport.codeExhausted.collect {
                codeExhausted = it
                publishUi()
            }
        }
    }

    fun setSettings(settings: JamSettings) {
        playback.allowSongEffects(settings.songEffects)
        hostState = hostState.apply(JamEvent.HostAction(HostAction.SetSettings(settings)))
        if (!settings.allowGuestFetch) {
            fetchQueues.keys.toList().forEach { cancelFetches(it, "disabled") }
        }
        broadcastState()
        publishUi()
    }

    val settings: JamSettings get() = hostState.settings

    /** A guest that is removed takes its aux with it, and the Jam gets a new code: the old one would let it straight back in. */
    fun kick(guestId: String) {
        cancelFetches(guestId)
        if (hostState.state.auxGuestId == guestId) takeAux()
        transport.kick(guestId)
        newCode() // the guest knows the old one
    }

    /** Hands queue control to [guestId] (a guest in the Jam); the guests learn it with the next state frame. */
    fun passAux(guestId: String) {
        val next = hostState.apply(JamEvent.HostAction(HostAction.PassAux(guestId)))
        if (next == hostState) return
        hostState = next
        broadcastState()
        publishUi()
    }

    fun takeAux() {
        val next = hostState.apply(JamEvent.HostAction(HostAction.TakeAux))
        if (next == hostState) return
        hostState = next
        broadcastState()
        publishUi()
    }

    /** The recap as of now (the player is read once more, so the song playing right now is in it). */
    fun recap(): JamRecap {
        recap.observe(synced().state)
        return recap.recap(env.nowMs())
    }

    /**
     * The host starts or stops offering Common ground. Starting makes a fresh session salt (kept in memory only) that
     * goes to the guests in the Jam state; guests then opt in on their own. Stopping forgets the salt and every list.
     */
    fun setCommonGround(enabled: Boolean) {
        if (enabled == commonWanted) return
        commonWanted = enabled
        commonJob?.cancel()
        if (!enabled) {
            openRoom(null, emptyMap())
            return
        }
        publishUi()
        commonJob = scope.launch {
            val salt = env.newSalt()
            val songs = env.library()
            val (room, local) = withContext(env.compute) {
                val local = CommonGround.index(salt, songs)
                CommonGroundRoom(salt, local.keys) to local
            }
            openRoom(room, local)
        }
    }

    private fun openRoom(room: CommonGroundRoom?, local: Map<String, Song>) {
        commonRoom = room
        commonLocal = local
        hostState = hostState.apply(JamEvent.HostAction(HostAction.SetCommonSalt(commonRoom?.salt)))
        broadcastState()
        publishUi()
    }

    /** Adds the songs everyone has to the host's queue; returns how many. */
    fun queueCommonGround(): Int {
        val songs = commonSongs()
        if (songs.isNotEmpty()) playback.addToQueue(songs)
        return songs.size
    }

    /** The songs of this library that every opted-in phone has, by title. */
    private fun commonSongs(): List<Song> =
        commonRoom?.common()?.mapNotNull { commonLocal[it] }?.sortedBy { it.title.lowercase() }.orEmpty()

    /** Every opted-in guest gets what all opted-in phones have (it changed when someone opted in, out or left). */
    private fun pushCommon() {
        val room = commonRoom ?: return
        val frame = JamCommonResult(room.participants, room.common().toList())
        room.guestIds.forEach { transport.sendTo(it, frame) }
        publishUi()
    }

    /** A fresh code (after too many wrong codes): guests in the Jam stay. */
    fun newCode() {
        var next: String
        do next = env.newCode() while (next == code)
        transport.replaceCode(next)
        code = next
        codeExhausted = false
        publishUi()
    }

    fun end() {
        playback.allowSongEffects(true)
        fetchQueues.keys.toList().forEach(::cancelFetches)
        jobs.forEach { it.cancel() }
        commonJob?.cancel()
        runCatching { advertisement?.close() }
        transport.stop()
    }

    private fun matcher(): JamSongMatcher {
        val songs = env.library()
        if (songs !== matcherSource) {
            matcherSource = songs
            matcher = JamSongMatcher(songs)
        }
        return matcher
    }

    /** [items] as the guests see them; mapped once per list, as the player reports far more often than its queue changes. */
    private fun jamSongs(items: List<QueueItemUi>): List<JamSong> {
        if (items !== mappedItems) {
            mappedSongs = items.map { it.song.toJamSong() }
            mappedItems = items
        }
        return mappedSongs
    }

    /** [hostState] brought up to the player as it is right now (queue, index, repeat, playing, position, host time). */
    private fun synced(): JamHostState {
        val q = playback.queue.value
        val queue = jamSongs(q.items)
        var s = hostState
        if (queue != s.state.queue || q.currentIndex != s.state.index) {
            s = s.apply(JamEvent.HostAction(HostAction.SetQueue(queue, q.currentIndex)))
        }
        val repeat = playback.player.value.repeat.toJam()
        if (repeat != s.state.repeat) s = s.apply(JamEvent.HostAction(HostAction.SetRepeat(repeat)))
        val now = env.nowMs()
        val position = playback.currentPositionMs()
        val mfx = playback.mfx.value
        if (mfx.effectiveSpeed != s.state.speed || mfx.effectivePitch != s.state.pitch) {
            s = s.apply(JamEvent.HostAction(HostAction.SetRate(mfx.effectiveSpeed, mfx.effectivePitch, position, now)))
        }
        val action = if (playback.player.value.isPlaying) HostAction.Play(position, now) else HostAction.Pause(position, now)
        return s.apply(JamEvent.HostAction(action))
    }

    /**
     * A seek changes neither the queue nor play/pause, so the snapshot flow misses it: every [SEEK_CHECK_MS] the
     * player's position is compared with the last broadcast's extrapolation (playing, at the host's speed) or its
     * frozen position (paused). A jump goes out as a new state with a higher [JamState.seekCount], which guests
     * follow at once, mid-song. With no broadcast for [KEEPALIVE_MS] the state goes out again (a guest treats an
     * unchanged state as a no-op).
     */
    private suspend fun watchSeeks() {
        while (true) {
            delay(SEEK_CHECK_MS)
            if (env.nowMs() - lastBroadcastAtMs >= KEEPALIVE_MS) {
                broadcastState()
                continue
            }
            val s = hostState.state
            val p = playback.player.value
            // Another entry (a song change the debounce has not sent yet) is not a seek; neither is a play/pause
            // change the debounce has not sent yet.
            if (s.playing != p.isPlaying || p.currentEntryUid != lastBroadcastUid) continue
            val position = playback.currentPositionMs()
            val expected = if (s.playing) s.positionMs + ((env.nowMs() - s.hostTimeMs) * s.speed).toLong() else s.positionMs
            val jump = position - expected - skippedSilenceMs
            if (s.playing && timeEffectActive && jump in 0..MAX_SKIPPED_SILENCE_MS) {
                skippedSilenceMs += jump // guests cannot skip along; a seek would cut into their song
                continue
            }
            if (abs(jump) > SEEK_TOLERANCE_MS) {
                hostState = hostState.apply(JamEvent.HostAction(HostAction.Seek(position, env.nowMs())))
                broadcastState()
            }
        }
    }

    private fun broadcastState() {
        hostState = synced()
        lastBroadcastAtMs = env.nowMs()
        skippedSilenceMs = 0
        lastBroadcastUid = playback.player.value.currentEntryUid
        recap.observe(hostState.state)
        transport.broadcast(JamStateFrame(hostState.state))
    }

    private fun onEvent(event: JamEvent) {
        when (event) {
            is JamEvent.GuestJoined -> {
                recap.person(event.id, event.name)
                hostState = synced().apply(event)
                // Only to this guest (a join or a reconnect): the others already have this state.
                transport.sendTo(event.id, JamStateFrame(hostState.state))
                publishUi()
            }
            is JamEvent.GuestLeft -> {
                cancelFetches(event.id)
                hostState = hostState.apply(event)
                if (commonRoom?.guestIds?.contains(event.id) == true) {
                    commonRoom?.remove(event.id)
                    pushCommon()
                }
                publishUi()
            }
            is JamEvent.CommonHashes -> {
                val room = commonRoom ?: return // nothing was offered: ignore an unsolicited list
                if (event.id !in hostState.guests) return
                room.submit(event.id, event.hashes) // an empty list opts out
                pushCommon()
            }
            is JamEvent.FetchRequest -> onFetchRequest(event.id, event.song)
            is JamEvent.AddRequest, is JamEvent.AddManyRequest -> {
                val now = synced()
                val after = now.apply(event)
                if (after == now) return // guests may not add, or the Jam queue is full
                // The songs that fit the Jam queue cap; ones the host lacks are left out. One batch is one queue edit.
                val songs = after.state.queue.drop(now.state.queue.size).mapNotNull(matcher()::match)
                if (songs.isNotEmpty()) playback.addToQueue(songs)
            }
            is JamEvent.Control -> {
                val now = synced()
                if (now.apply(event) == now) return // not allowed, or nothing to do
                // Next/Previous jump to the entry instead of skipping: a guest's skip is that guest's, not the host's.
                val q = playback.queue.value
                when (event.action) {
                    JamAction.Play -> playback.play()
                    JamAction.Pause -> playback.pause()
                    JamAction.Next -> q.items.getOrNull(q.currentIndex + 1)?.let { playback.skipToQueueItem(it.entryUid) }
                    JamAction.Previous -> q.items.getOrNull(q.currentIndex - 1)?.let { playback.skipToQueueItem(it.entryUid) }
                }
            }
            is JamEvent.HostAction -> Unit
        }
    }

    /**
     * Queues a missing song for an authenticated guest; it goes out in bounded chunks over the encrypted Jam channel.
     * Only served when [JamSettings.allowGuestFetch] is enabled and [song] is currently in the host's Jam queue.
     */
    private fun onFetchRequest(guestId: String, song: JamSong) {
        if (guestId !in hostState.guests) return
        if (!hostState.settings.allowGuestFetch) {
            transport.sendTo(guestId, JamFetchError(song, "disabled"))
            return
        }
        if (playback.queue.value.items.none { it.song.toJamSong() == song }) {
            transport.sendTo(guestId, JamFetchError(song, "not_found"))
            return
        }
        val waiting = fetchQueues.getOrPut(guestId) { ArrayDeque() }
        if (song in waiting) return
        if (waiting.size >= MAX_WAITING_FETCHES) {
            transport.sendTo(guestId, JamFetchError(song, "busy"))
            return
        }
        waiting += song
        if (guestId !in fetchJobs) fetchJobs[guestId] = scope.launch { serveFetches(guestId, waiting) }
    }

    /** One guest's songs, one after the other. */
    private suspend fun serveFetches(guestId: String, waiting: ArrayDeque<JamSong>) {
        while (true) {
            val song = waiting.firstOrNull() ?: break
            val failure = fetchSlots.withPermit { sendSong(guestId, song) }
            waiting.removeFirst()
            if (failure != null) transport.sendTo(guestId, JamFetchError(song, failure))
        }
        fetchJobs.remove(guestId)
    }

    /** Reads and sends [song] piece by piece, as fast as this guest takes it; returns why it did not arrive, or null. */
    private suspend fun sendSong(guestId: String, song: JamSong): String? {
        val local = playback.queue.value.items.firstOrNull { it.song.toJamSong() == song }?.song ?: return "not_found"
        val source = openOrNull(local) ?: return "too_large"
        return source.use {
            val total = ((it.size + FETCH_CHUNK_BYTES - 1) / FETCH_CHUNK_BYTES).toInt()
            for (i in 0 until total) {
                val data = try {
                    it.nextBase64(FETCH_CHUNK_BYTES)
                } catch (e: IOException) {
                    ""
                }
                if (data.isEmpty()) return "error" // the file changed or broke off
                if (!transport.sendBulk(guestId, JamFetchChunk(song, i, total, it.extension, data))) return null // it left
            }
            null
        }
    }

    private suspend fun openOrNull(song: Song): JamSongSource? = try {
        env.openSong(song)
    } catch (e: IOException) {
        null
    }

    /** Stops what [guestId] still waits for; [reason] tells it that nothing more comes. */
    private fun cancelFetches(guestId: String, reason: String? = null) {
        fetchJobs.remove(guestId)?.cancel()
        val waiting = fetchQueues.remove(guestId) ?: return
        if (reason != null) waiting.forEach { transport.sendTo(guestId, JamFetchError(it, reason)) }
    }

    private fun publishUi() = publish(
        JamUiState.Hosting(
            code = code,
            port = port,
            guests = hostState.guests.map { (id, info) -> JamGuestUi(id, info.name) },
            settings = hostState.settings,
            codeExhausted = codeExhausted,
            hostSpeedEffectActive = timeEffectActive,
            auxGuestId = hostState.auxHolder,
            commonGround = CommonGroundUi(
                offered = true,
                enabled = commonWanted,
                participants = commonRoom?.participants ?: 0,
                songs = commonSongs(),
            ),
        ),
    )

    private fun RepeatMode.toJam() = when (this) {
        RepeatMode.Off -> JamRepeat.Off
        RepeatMode.All -> JamRepeat.All
        RepeatMode.One -> JamRepeat.One
    }

    companion object {
        private const val HOST_KEY = "host" // guest ids are hex, so they never collide with it

        /** How often the host checks for a seek (a position jump without a queue or transport change). */
        const val SEEK_CHECK_MS = 500L
        /** The current state is sent again this often, so a guest that missed a frame catches up. */
        const val KEEPALIVE_MS = 30_000L
        /** A position this far from the extrapolated one is a seek (well above player jitter). */
        const val SEEK_TOLERANCE_MS = 600L
        /** Silence skipped between two checks; a larger jump is the user's. */
        const val MAX_SKIPPED_SILENCE_MS = 5_000L
        /** Songs on their way at once, over all guests, and songs one guest may wait for. */
        const val PARALLEL_FETCHES = 2
        const val MAX_WAITING_FETCHES = 50
    }
}

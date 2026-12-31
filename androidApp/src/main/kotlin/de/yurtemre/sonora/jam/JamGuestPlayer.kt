package de.yurtemre.sonora.jam

import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.PlayerUiState
import de.yurtemre.sonora.shared.jam.ClockSync
import de.yurtemre.sonora.shared.jam.GuestPlan
import de.yurtemre.sonora.shared.jam.JamRepeat
import de.yurtemre.sonora.shared.jam.JamState
import de.yurtemre.sonora.shared.jam.nextPlayableIndex
import de.yurtemre.sonora.shared.jam.planPlayback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Puts the host's [JamState]s on the guest's player ([JamMirror]).
 *
 * Sound quality beats exact sync: never a speed or pitch change to chase the host and never a seek for drift while a
 * song plays. Two things the host does on purpose are followed at once, though: its playback rate ([JamState.speed],
 * [JamState.pitch]) and its seeks ([JamState.seekCount] went up). A song starts
 * when the local clock reaches the host's anchor (plus the speaker delay), or at once where the host is now when
 * that time has passed. Drift above 2 s seen while playing cuts the player's run to the current song, so the guest
 * can never start the next song before the host (a guest ahead goes quiet at the song's end; one behind finishes its
 * song) and the next song starts from the host's frame at the host's position; the same drift is also corrected by
 * one seek at the next pause or resume. In sync, the player rolls on to the next song by itself, gapless.
 * Songs this phone lacks never reach the player (no stats); the next one it has waits, cued at its start.
 * The host's Repeat One is mirrored by a run of just the current song that the guest's player loops by itself, so the
 * host's "same song, position 0" frame at each loop is no change (never a reload or cut); with Repeat All the song
 * before the first is the last one, so the host's wrap-around lets the guest's last song finish like any other.
 *
 * A pause the phone made by itself for the audio route ([onSystemPause]: headphones unplugged, audio focus lost for
 * good) latches [pausedBySystem]: while it is set, host frames never start the player (a new song is only cued), so
 * music never comes out of the speaker by surprise. The user's play ([resumeFromSystemPause]) or the player starting
 * by itself on a safe output ([clearSystemPause]) ends it.
 *
 * While another app has the audio for a moment ([PlayerUiState.interrupted]: a call, a voice message), host frames do
 * not start the player either; when it is over the guest goes straight to where the host is ([onInterruptionOver]).
 */
internal class JamGuestPlayer(
    private val scope: CoroutineScope,
    private val playback: PlaybackConnection,
    private val env: JamEnvironment,
    private val library: JamLibrary,
    /** The current connection's clock (read inside `synchronized`). */
    private val clock: () -> ClockSync,
) {
    val mirror = JamMirror(playback)
    private var latest: JamState? = null
    /** Drift above the threshold was seen while playing: seek at the next pause or resume. */
    private var pendingSeek = false
    /** The player stood still while the host went on (an interruption): follow like a seek by the host, once. */
    private var rejoin = false
    /** The host's seek count as of the last frame; null before the first one (a join is not a seek). */
    private var lastSeekCount: Int? = null
    private var startJob: Job? = null
    /** Waits for this phone's song to end before the next one starts (trailing or trimmed). */
    private var tailJob: Job? = null

    /** This phone paused itself for the audio route: host frames do not start it again (see the class doc). */
    var pausedBySystem = false
        private set

    /** Host frames must not start the player now. */
    private val held get() = pausedBySystem || playback.player.value.interrupted

    /** The service paused for the audio route: stay paused (a delayed start waiting to play is dropped too). */
    fun onSystemPause() {
        if (!mirror.active) return
        pausedBySystem = true
        startJob?.cancel()
        mirror.onSystemPause()
    }

    /** The user pressed play: rejoin where the host is now (a seek while still paused, then the start). */
    fun resumeFromSystemPause() {
        if (!pausedBySystem) return
        pausedBySystem = false
        latest?.let(::onState)
    }

    /** The player started by itself (e.g. headphones back with "resume on connect"): nothing to hold any more. */
    fun clearSystemPause() {
        pausedBySystem = false
    }

    /** Another app took the audio for a moment: nothing starts until it is over (a delayed start is dropped too). */
    fun onInterrupted() {
        if (!mirror.active) return
        startJob?.cancel()
        mirror.onSystemPause()
    }

    /**
     * The audio is free again: go to where the host is, whether or not the player went on by itself. At once while
     * [connected], else with the host's next state.
     */
    fun onInterruptionOver(connected: Boolean) {
        if (!mirror.active) return
        rejoin = true
        if (connected && !pausedBySystem) latest?.let(::onState)
    }

    fun cancel() {
        startJob?.cancel()
        tailJob?.cancel()
    }

    fun onState(s: JamState) {
        latest = s
        cancel()
        val seeked = rejoin || lastSeekCount?.let { it != s.seekCount } ?: false
        rejoin = false
        lastSeekCount = s.seekCount
        val now = env.nowMs()
        val v = mirror.view()
        val current = s.queue.getOrNull(s.index)?.let(library::match)
        val sameSong = mirror.active && current != null && v.songId == current.id
        // Songs can have a speed of their own: the one before it finishes at its own.
        if (sameSong || !finishesPrevious(s, v)) mirror.setRate(s.speed, s.pitch)
        val actual = if (sameSong) v.positionMs else null
        val c = clock()
        val plan = synchronized(c) { planPlayback(s, library::match, c, now, actual) }
        when {
            plan is GuestPlan.Skip -> onMissing(s, v)
            sameSong -> onSameSong(s, plan as GuestPlan.Play, v, now, seeked)
            else -> onNewSong(s, plan as GuestPlan.Play, v, now)
        }
    }

    /** A dropped connection or the end of the Jam: the current song plays on, nothing follows it. */
    fun keepCurrentSongOnly() {
        if (mirror.active) mirror.trimToCurrent(mirror.view())
    }

    private fun onSameSong(s: JamState, plan: GuestPlan.Play, v: LocalView, now: Long, seeked: Boolean) {
        if (s.playing) {
            if (v.playing) {
                if (seeked) {
                    // The host jumped: follow at once to where it is now (never for mere drift).
                    playback.seekTo(jamStart(plan, now, env.speakerDelayMs()).positionMs)
                    pendingSeek = false
                    mirror.untrim()
                    refreshRun(s, v)
                } else if (plan.seekOnNextBoundary) {
                    pendingSeek = true // never mid-song: the seek waits for the next pause
                    mirror.trimToCurrent(v, keepLoop = true) // and the next song waits for the host
                    mirror.setRepeatOne(v, s.repeat == JamRepeat.One)
                } else {
                    refreshRun(s, v)
                }
                return
            }
            if (held) { // never started by the host: the user resumes (or the phone, when its audio is free and safe)
                if (seeked) pendingSeek = true // the jump is made then
                refreshRun(s, v)
                return
            }
            val start = jamStart(plan, now, env.speakerDelayMs())
            if (plan.seekOnNextBoundary || pendingSeek || seeked) playback.seekTo(start.positionMs) // paused: inaudible
            pendingSeek = false
            mirror.untrim()
            refreshRun(s, v)
            startAt(start.atLocalMs ?: now)
        } else {
            // The host stopped at the end of the queue's last song: ours ends by itself a moment later.
            val queueOver = s.index == s.queue.lastIndex && s.positionMs >= s.queue[s.index].durationMs - NATURAL_END_MS
            if (v.playing && queueOver) return
            mirror.pause() // also while still buffering
            if (plan.seekOnNextBoundary || pendingSeek || seeked) playback.seekTo(plan.positionMs)
            pendingSeek = false
            mirror.untrim()
            refreshRun(s, v.copy(playing = false))
        }
    }

    private fun onNewSong(s: JamState, plan: GuestPlan.Play, v: LocalView, now: Long) {
        val remaining = v.remainingMs ?: Long.MAX_VALUE
        if (finishesPrevious(s, v)) {
            // In sync, our player moves on by itself (gapless). Otherwise our song finishes first, uncut.
            if (!mirror.trimmed && nextInRun(v) == plan.song.id && remaining < NATURAL_END_MS) {
                takeRateAfter(v.songId)
                return
            }
            mirror.trimToCurrent(v) // else the player would roll on into the next song from 0 by itself
            awaitSongEnd(v.songId)
            return
        }
        pendingSeek = false
        val run = runFor(s, s.index)
        val repeatOne = s.repeat == JamRepeat.One
        if (!s.playing || held) { // after a system pause or during a call the new song is only cued
            mirror.load(run, 0, plan.positionMs, play = false, repeatOne)
            return
        }
        val start = jamStart(plan, now, env.speakerDelayMs())
        if (start.atLocalMs == null) {
            mirror.load(run, 0, start.positionMs, play = true, repeatOne)
            logStartGap(now)
        } else {
            mirror.load(run, 0, start.positionMs, play = false, repeatOne)
            startAt(start.atLocalMs)
        }
    }

    /** The host plays a song this phone lacks: silence, with the next song it has cued at its start. */
    private fun onMissing(s: JamState, v: LocalView) {
        pendingSeek = false
        val previous = previousSong(s)
        val finishing = mirror.active && v.playing && v.songId == previous?.id && (v.remainingMs ?: Long.MAX_VALUE) < NATURAL_END_MS
        if (finishing) return // its run ends right there: the player stops by itself
        val next = nextPlayableIndex(s, library::match, s.index + 1)
        if (next == null) {
            if (v.playing) mirror.pause()
            return
        }
        val run = runFor(s, next)
        val repeatOne = s.repeat == JamRepeat.One
        val cued = mirror.active && !v.playing && v.songId == run.first().id && (v.positionMs ?: 0L) == 0L &&
            mirror.repeatOne == repeatOne
        if (!cued) mirror.load(run, 0, 0, play = false, repeatOne)
    }

    /**
     * Keeps the playing entry and replaces what follows it when the host's queue or repeat mode changed. While
     * trimmed only the looping follows the host (the run stays cut).
     */
    private fun refreshRun(s: JamState, v: LocalView) {
        val repeatOne = s.repeat == JamRepeat.One
        if (mirror.trimmed) {
            mirror.setRepeatOne(v, repeatOne)
            return
        }
        val position = v.positionMs ?: return // the player has not reported the last load yet: the next frame does it
        val run = runFor(s, s.index)
        val loaded = mirror.run.dropWhile { it.id != v.songId }
        if (run.map { it.id } != loaded.map { it.id } || mirror.repeatOne != repeatOne) {
            mirror.load(run, 0, position, v.playing, repeatOne)
        }
    }

    /** The run from [from]; on Repeat One only that song (the player loops it, nothing follows it). */
    private fun runFor(s: JamState, from: Int) =
        library.runFrom(s, from).let { if (s.repeat == JamRepeat.One) it.take(1) else it }

    /** The song the host played before the current one: on Repeat All the first song follows the last. */
    private fun previousSong(s: JamState) =
        s.queue.getOrNull(if (s.index == 0 && s.repeat == JamRepeat.All) s.queue.lastIndex else s.index - 1)?.let(library::match)

    /** The host has moved on, and the song before is still about to end here: it is not cut. */
    private fun finishesPrevious(s: JamState, v: LocalView): Boolean =
        mirror.active && s.playing && v.playing && v.songId != null && v.songId == previousSong(s)?.id &&
            (v.remainingMs ?: Long.MAX_VALUE) < TAIL_WAIT_MS

    /** The player rolls on from [songId] by itself; the next song plays at the host's current rate. */
    private fun takeRateAfter(songId: Long?) {
        tailJob = scope.launch {
            playback.player.first { it.currentSong?.id != songId }
            latest?.let { mirror.setRate(it.speed, it.pitch) }
        }
    }

    private fun awaitSongEnd(songId: Long?) {
        tailJob = scope.launch {
            playback.player.first { !it.isPlaying || it.currentSong?.id != songId }
            latest?.let(::onState)
        }
    }

    private fun nextInRun(v: LocalView): Long? {
        val i = mirror.run.indexOfFirst { it.id == v.songId }
        return if (i < 0) null else mirror.run.getOrNull(i + 1)?.id
    }

    /** Plays when the local clock reaches [atLocalMs] (a delayed start, never a faster one). */
    private fun startAt(atLocalMs: Long) {
        startJob = scope.launch {
            val wait = atLocalMs - env.nowMs()
            if (wait > 0) delay(wait)
            mirror.play()
            logStartGap(atLocalMs)
        }
    }

    /** Debug builds only: how late the first audio came after the intended start, with the clock offset. */
    private fun logStartGap(intendedLocalMs: Long) {
        val log = env.debugLog ?: return
        val c = clock()
        scope.launch {
            withTimeoutOrNull(START_LOG_TIMEOUT_MS) { playback.player.first { it.isPlaying } } ?: return@launch
            val gap = env.nowMs() - intendedLocalMs
            val offset = synchronized(c) { c.offsetMs() }
            log("Jam start gap $gap ms (intended $intendedLocalMs, clock offset $offset ms, speaker delay ${env.speakerDelayMs()} ms)")
        }
    }

    companion object {
        /** A song this close to its end rolls on to the next by itself when in sync. */
        const val NATURAL_END_MS = 3_000L
        /** A song this close to its end finishes before the next one starts (instead of being cut). */
        const val TAIL_WAIT_MS = 10_000L
        private const val START_LOG_TIMEOUT_MS = 10_000L
    }
}

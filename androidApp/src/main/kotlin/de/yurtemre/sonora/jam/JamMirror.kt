package de.yurtemre.sonora.jam

import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.QueueSnapshot
import de.yurtemre.sonora.shared.jam.GuestPlan
import de.yurtemre.sonora.shared.jam.JamSong
import de.yurtemre.sonora.shared.jam.JamSongMatcher
import de.yurtemre.sonora.shared.jam.JamState
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.Song

/**
 * The guest's player while it mirrors a Jam. The first [load] keeps the guest's own queue (index, position, shuffle
 * and repeat) in memory; [restore] brings it back. The mirror itself is never persisted (the playback service stops
 * saving while it is loaded), so an app killed mid-Jam comes back with the guest's own queue.
 *
 * The player reports a load or a play/pause a moment later ([PlaybackConnection.player] is asynchronous), so the
 * mirror remembers what it asked for; [view] answers with that until the player has caught up.
 */
internal class JamMirror(private val playback: PlaybackConnection) {
    private var previous: QueueSnapshot? = null
    private var loadedSongId: Long? = null
    private var intendedPlaying = false
    private var confirmed = false
    private var ownEntryUid: Long? = null

    var active = false
        private set

    /** The songs in the player, in order (only songs this phone has, never past a missing one). */
    var run: List<Song> = emptyList()
        private set

    /** The run was cut to the current song (drift): it stops at that song's end, the host's frame starts the next. */
    var trimmed = false
        private set

    /** The player loops its current song (the host is on Repeat One). */
    var repeatOne = false
        private set

    private var speed = 1f
    private var pitch = 1f

    /** The host's playback rate: sent to the player now and again after every load (the first one resets it). */
    fun setRate(speed: Float, pitch: Float) {
        if (speed == this.speed && pitch == this.pitch) return
        this.speed = speed
        this.pitch = pitch
        if (active) playback.setMirrorRate(speed, pitch)
    }

    fun load(songs: List<Song>, index: Int, positionMs: Long, play: Boolean, repeatOne: Boolean = this.repeatOne) {
        if (!active) {
            previous = playback.queueSnapshot()
            active = true
            // The guest's own entry may be the same song: only a new entry shows the mirror has loaded.
            ownEntryUid = playback.player.value.currentEntryUid
        }
        run = songs
        trimmed = false
        loadedSongId = songs.getOrNull(index)?.id
        intendedPlaying = play
        confirmed = false
        this.repeatOne = repeatOne
        playback.setMirrorQueue(songs, index, positionMs, play, repeatOne)
        playback.setMirrorRate(speed, pitch)
    }

    /**
     * Switches the player's looping of the song [view] plays (same run, so the playing entry stays: no gap, no
     * seek); a trimmed run stays trimmed.
     */
    fun setRepeatOne(view: LocalView, repeatOne: Boolean) {
        if (repeatOne == this.repeatOne) return
        val position = view.positionMs ?: return // not reported yet: the next frame does it
        val index = run.indexOfFirst { it.id == view.songId }.takeIf { it >= 0 } ?: return
        val wasTrimmed = trimmed
        load(run, index, position, view.playing, repeatOne)
        trimmed = wasTrimmed
    }

    /**
     * Leaves only the song [view] plays in the player (it plays on, gapless); nothing follows it, and it no longer
     * loops: a looping song would never end, so neither the end of a Jam nor a host skip could be waited out.
     */
    fun trimToCurrent(view: LocalView, keepLoop: Boolean = false) {
        // Not reported yet: the player's position may still be the guest's own song's; the next frame decides.
        val position = view.positionMs ?: return
        val song = run.firstOrNull { it.id == view.songId } ?: return
        val loop = keepLoop && repeatOne
        if (run.map { it.id } != listOf(song.id) || repeatOne != loop) load(listOf(song), 0, position, view.playing, repeatOne = loop)
        trimmed = true
    }

    /** The drift was corrected (a seek at a pause): the following songs may come back. */
    fun untrim() {
        trimmed = false
    }

    fun play() {
        intendedPlaying = true
        confirmed = false
        playback.play()
    }

    /** The service paused the player by itself (audio route): what it plays now is no longer what was asked. */
    fun onSystemPause() {
        intendedPlaying = false
        confirmed = false
    }

    fun pause() {
        intendedPlaying = false
        confirmed = false
        playback.pause()
    }

    /** What the player plays now, or what it was just asked to play while it has not reported that yet. */
    fun view(): LocalView {
        val p = playback.player.value
        if (!active) return LocalView(p.currentSong?.id, p.isPlaying, null, null)
        val mirrorEntry = ownEntryUid == null || p.currentEntryUid != ownEntryUid
        if (!confirmed && mirrorEntry && p.currentSong?.id == loadedSongId && (p.isPlaying == intendedPlaying || p.isBuffering)) {
            confirmed = true
            ownEntryUid = null
        }
        if (!confirmed) return LocalView(loadedSongId, intendedPlaying, null, null)
        val position = playback.currentPositionMs()
        return LocalView(
            songId = p.currentSong?.id,
            playing = p.isPlaying || (p.isBuffering && intendedPlaying),
            positionMs = position,
            remainingMs = (p.durationMs - position).takeIf { p.durationMs > 0 },
        )
    }

    fun restore() {
        if (!active) return
        active = false
        run = emptyList()
        loadedSongId = null
        ownEntryUid = null
        repeatOne = false
        speed = 1f
        pitch = 1f
        playback.endMirror(previous)
        previous = null
    }
}

/** The guest player as [JamMirror.view] sees it; [positionMs] / [remainingMs] are null until the player reported. */
internal data class LocalView(val songId: Long?, val playing: Boolean, val positionMs: Long?, val remainingMs: Long?)

/** Jam song → local song; what a Jam song matches (or that nothing does) is kept until the library list changes. */
internal class JamLibrary(private val library: () -> List<Song>) {
    private var source: List<Song>? = null
    private var matcher = JamSongMatcher(emptyList())
    /** Songs this phone lacks are in it with null. */
    private val cache = HashMap<JamSong, Song?>()
    private val fetched = LinkedHashMap<JamSong, Song>()

    fun putFetched(jamSong: JamSong, song: Song) {
        fetched[jamSong] = song
    }

    fun isFetched(jamSong: JamSong): Boolean = jamSong in fetched

    fun clearFetched() = fetched.clear()

    fun songs(): List<Song> = if (fetched.isEmpty()) library() else library() + fetched.values

    fun match(song: JamSong): Song? {
        fetched[song]?.let { return it }
        val current = library()
        if (current !== source) {
            source = current
            matcher = JamSongMatcher(current)
            cache.clear()
        }
        // Not getOrPut: it would look for a missing song again every time, because its answer is null.
        if (song !in cache) cache[song] = matcher.match(song)
        return cache[song]
    }

    /**
     * The songs from jam index [from] on that this phone has, up to (not including) the first one it lacks: the
     * player stops there by itself, so the guest never plays a song before the host gets to it.
     */
    fun runFrom(state: JamState, from: Int): List<Song> =
        state.queue.drop(from.coerceAtLeast(0)).asSequence().map(::match).takeWhile { it != null }.filterNotNull().toList()
}

/** When ([atLocalMs], null = at once) and where ([positionMs]) a guest starts a song. */
internal data class JamStart(val atLocalMs: Long?, val positionMs: Long)

/**
 * Applies the speaker delay ([speakerDelayMs], clamped to [AppSettings.JAM_SPEAKER_DELAY_RANGE_MS]) to [plan]. A
 * start in the future waits for the clock (never a faster start). A start already past begins at once where the
 * host is now: [GuestPlan.Play.positionMs] already runs on from the anchor to now, so that elapsed time is taken
 * out once and only the time since the (delayed) start is added back, never both.
 */
internal fun jamStart(plan: GuestPlan.Play, nowMs: Long, speakerDelayMs: Int): JamStart {
    val delay = speakerDelayMs.coerceIn(AppSettings.JAM_SPEAKER_DELAY_RANGE_MS).toLong()
    val at = plan.startAtLocalMs + delay
    val anchored = plan.positionMs - (nowMs - plan.startAtLocalMs).coerceAtLeast(0)
    return if (at > nowMs) JamStart(at, anchored) else JamStart(null, (anchored + (nowMs - at)).coerceAtLeast(0))
}

fun Song.toJamSong() = JamSong(title, artist, album, durationMs)

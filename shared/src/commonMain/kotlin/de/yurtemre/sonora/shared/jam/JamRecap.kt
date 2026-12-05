package de.yurtemre.sonora.shared.jam

/** Someone who was in the Jam, by the display name the protocol already shares ([JamHello.name], the host's name). */
data class JamRecapPerson(val name: String, val isHost: Boolean, val isYou: Boolean)

/**
 * What one device remembers of a Jam that ended: who was there, how long it ran and the songs that played, in order.
 * Built and kept in memory on this device only; nothing is uploaded or stored (the person may save [songs] as a local
 * playlist).
 */
data class JamRecap(
    val people: List<JamRecapPerson>,
    val durationMs: Long,
    val songs: List<JamSong>,
) {
    val songCount: Int get() = songs.size

    /** A recap is only worth a sheet when something happened: a song played or someone else was there. */
    val isWorthShowing: Boolean get() = songs.isNotEmpty() || people.size > 1
}

/**
 * Collects a [JamRecap] while a Jam runs (pure: the caller passes the clock). People are kept in the order they first
 * showed up, once per [key] (a reconnect is the same person). A song counts when the Jam state is playing it and it
 * differs from the song counted last, so pausing, seeking, repeat-one loops and the host's repeated state frames do
 * not add rows, while going back to an earlier song does.
 */
class JamRecapTracker(private val startedAtMs: Long) {
    private val people = LinkedHashMap<String, JamRecapPerson>()
    private val songs = mutableListOf<JamSong>()

    /** Remembers [name] under [key] the first time only; the host goes first however the calls are ordered. */
    fun person(key: String, name: String, isHost: Boolean = false, isYou: Boolean = false) {
        if (key !in people) people[key] = JamRecapPerson(name, isHost, isYou)
    }

    /** Looks at a Jam state (host: its own, guest: a received one). */
    fun observe(state: JamState) {
        if (!state.playing) return
        val song = state.queue.getOrNull(state.index) ?: return
        if (song != songs.lastOrNull()) songs += song
    }

    /** The recap as of [nowMs] (a clock that never runs backwards; a negative span is shown as 0). */
    fun recap(nowMs: Long): JamRecap = JamRecap(
        people = people.values.sortedBy { if (it.isHost) 0 else 1 }, // stable sort: others keep their join order
        durationMs = (nowMs - startedAtMs).coerceAtLeast(0),
        songs = songs.toList(),
    )
}

package de.yurtemre.sonora.shared.devicesync

import de.yurtemre.sonora.shared.backup.BackupSongRef
import de.yurtemre.sonora.shared.backup.SongMatcher
import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.shared.model.Song
import kotlinx.serialization.Serializable

/** What finds a counted song again after it was moved on this phone. */
@Serializable
data class LedgerSong(val title: String, val artist: String, val album: String, val durationMs: Long)

/**
 * The plays of one origin. [seen]: the highest counters received so far. [included]: how much of them is part of this
 * phone's own statistics (less than [seen] after a statistics reset here).
 */
@Serializable
data class LedgerOrigin(val seen: SyncStats = SyncStats(), val included: SyncStats = SyncStats())

/**
 * Remembers which plays in this phone's statistics came from which phone, so that every play counts once however phones
 * sync (DSYNC-18, see [SyncOrigins]). Songs are keyed by *this phone's* path: what the sender calls the file does not
 * matter, and [locatedIn] follows files moved here. Pure; [de.yurtemre.sonora.shared.repo.impl.PlayLedgerStore] keeps it.
 */
@Serializable
data class PlayLedger(
    /** Statistics resets on this phone; each starts a new origin id. */
    val resets: Int = 0,
    val songs: Map<String, LedgerSong> = emptyMap(),
    val origins: Map<String, LedgerOrigin> = emptyMap(),
    /** Devices whose [SyncOrigins.legacy] has been taken into account. */
    val settled: Set<String> = emptySet(),
    /** Devices with a version before origins that reset their statistics: their old baseline no longer applies. */
    val restarted: Set<String> = emptySet(),
    /** This phone's statistics no longer hold what a version before origins imported. */
    val legacyDropped: Boolean = false,
) {
    /** [delta] is what to add here, keyed by this phone's paths. */
    data class Received(val ledger: PlayLedger, val delta: SyncStats)

    fun ownOrigin(deviceId: String): String = if (resets == 0) deviceId else "$deviceId#$resets"

    /** After a reset nothing received is part of the statistics any more, but it stays seen: it must not come back. */
    fun afterStatsReset(): PlayLedger =
        copy(resets = resets + 1, origins = origins.mapValues { it.value.copy(included = SyncStats()) }, legacyDropped = true)

    /** The ledger with the current paths of [library]. Songs that are gone keep their entry, for when they return. */
    fun locatedIn(library: List<Song>): PlayLedger {
        if (songs.isEmpty()) return this
        val refs = songs.entries.mapIndexed { i, (path, s) ->
            // The sign tells files and CUE tracks apart (SongMatcher), the number is only an index.
            val id = if (isCueTrack(path)) -(i + 1L) else i + 1L
            BackupSongRef(id, path, s.title, s.artist, s.album, s.durationMs)
        }
        val pathById = library.associate { it.id to it.filePath }
        val moved = HashMap<String, String>()
        for ((ref, id) in SongMatcher.match(refs, library)) {
            val old = refs[(if (ref < 0) -ref else ref).toInt() - 1].path
            val new = pathById.getValue(id)
            if (old != new) moved[old] = new
        }
        return renamed(moved)
    }

    /** Entries follow [oldToNew] paths; two that meet become one (their plays were summed in the statistics as well). */
    fun renamed(oldToNew: Map<String, String>): PlayLedger {
        if (oldToNew.isEmpty()) return this
        fun name(path: String) = oldToNew[path] ?: path
        return copy(
            songs = songs.mapKeys { name(it.key) },
            origins = origins.mapValues { (_, o) ->
                LedgerOrigin(o.seen.rekeyed(::name, ::maxOf), o.included.rekeyed(::name, Int::plus))
            },
        )
    }

    /** Which part of the totals of this phone ([library] = the paths that are sent) came from elsewhere. */
    fun export(deviceId: String, library: Set<String>): SyncOrigins = SyncOrigins(
        self = ownOrigin(deviceId),
        relayed = origins.mapValues { (_, o) -> o.included.rekeyed({ it.takeIf(library::contains) }, Int::plus) }
            .filterValues { it != SyncStats() },
    )

    /**
     * Takes in [bundle] from [senderId]. [localPath]: sender path -> path here, for the matched songs. [library] is this
     * phone's, with this ledger already [locatedIn] it. [baselineOf]: what a version before origins imported from a
     * device, named by that device's paths.
     */
    fun receive(
        bundle: SyncBundle,
        senderId: String,
        ownDeviceId: String,
        localPath: Map<String, String>,
        library: List<Song>,
        baselineOf: (String) -> SyncStats?,
    ): Received {
        val sent = bundle.origins
        val self = sent?.self?.takeIf { isOriginId(it) && deviceOf(it) == senderId } ?: senderId
        val relayed = sent?.relayed.orEmpty()
            .filterKeys { isOriginId(it) && deviceOf(it) != ownDeviceId && deviceOf(it) != senderId }
            .entries.take(MAX_ORIGINS).associate { (id, s) -> id to s.rekeyed(localPath::get, Int::plus) }
        val own = relayed.values.fold(bundle.stats.rekeyed(localPath::get, Int::plus), SyncStats::minus)
        val finder = PathFinder(localPath, library)

        var nextRestarted = restarted
        fun seenFrom(origin: String): SyncStats {
            val entry = origins[origin]?.seen
            val baseline = if (origin in nextRestarted) null else baselineOf(origin)?.rekeyed(finder::find, ::maxOf)
            return when {
                baseline == null -> entry ?: SyncStats()
                entry == null -> baseline
                // The rest of the baseline was taken over with the entry; only its songs can match later.
                else -> entry.copy(songs = merged(entry.songs, baseline.songs) { a, b -> a.combine(b, ::maxOf) })
            }
        }

        val next = LinkedHashMap(origins)
        var added = SyncStats()
        fun take(origin: String, now: SyncStats, seen: SyncStats, seenAfter: SyncStats) {
            val delta = now.minus(seen)
            next[origin] = LedgerOrigin(seenAfter, (origins[origin]?.included ?: SyncStats()).combine(delta, Int::plus))
            added = added.combine(delta, Int::plus)
        }
        for ((origin, now) in relayed) seenFrom(origin).let { take(origin, now, it, it.combine(now, ::maxOf)) }

        var seen = seenFrom(self)
        if (sent == null && bundle.stats.completeListens < seen.completeListens) {
            // A sender without origin ids starts from zero under the same id: all it has now is new.
            nextRestarted = nextRestarted + senderId
            seen = SyncStats()
        }
        if (sent != null && senderId !in settled) {
            // Its own plays still hold what it once took from this phone. From here on they are simply its own.
            val legacy = sent.legacy?.rekeyed(PathFinder(emptyMap(), library)::find, ::maxOf) ?: SyncStats()
            val known = seen.combine(legacy, Int::plus)
            take(self, own, known, own.copy(songs = known.songs + own.songs))
        } else {
            take(self, own, seen, seen.combine(own, ::maxOf))
        }

        val byPath = library.associateBy { it.filePath }
        val counted = next.values.flatMapTo(HashSet()) { it.seen.songs.keys }
        val ledger = copy(
            songs = songs + counted.mapNotNull { p -> byPath[p]?.let { p to LedgerSong(it.title, it.artist, it.album, it.durationMs) } },
            origins = next,
            settled = if (sent != null) settled + senderId else settled,
            restarted = nextRestarted,
        )
        val lastPlayed = bundle.stats.songs.entries.mapNotNull { (path, c) ->
            val here = localPath[path] ?: return@mapNotNull null
            c.lastPlayedAtMs?.let { here to it }
        }.toMap()
        val delta = added.copy(
            songs = (added.songs.keys + lastPlayed.keys).associateWith {
                (added.songs[it] ?: SongCounters()).copy(lastPlayedAtMs = lastPlayed[it])
            },
            firstPlayedPath = bundle.stats.firstPlayedPath?.let(localPath::get),
            firstPlayedDate = bundle.stats.firstPlayedDate,
            recentlyPlayed = bundle.stats.recentlyPlayed.entries
                .mapNotNull { (path, ms) -> localPath[path]?.let { it to ms } }.toMap(),
        )
        return Received(ledger, delta)
    }

    /** Finds the path here for a path of an old baseline: as the sender names it now, else by folder and file name. */
    private class PathFinder(private val localPath: Map<String, String>, library: List<Song>) {
        private val here = library.mapTo(HashSet()) { it.filePath }
        private val senderTails = uniqueTails(localPath.keys)
        private val tails = uniqueTails(here)

        fun find(path: String): String? {
            val tail = SongMatcher.pathTail(path)
            return localPath[path] ?: senderTails[tail]?.let(localPath::get) ?: path.takeIf(here::contains) ?: tails[tail]
        }

        private fun uniqueTails(paths: Collection<String>): Map<String, String> =
            paths.groupBy(SongMatcher::pathTail).filterValues { it.size == 1 }.mapValues { it.value.single() }
    }

    companion object {
        /** Origins accepted from one sender; a household has a handful. */
        private const val MAX_ORIGINS = 64
        private val ORIGIN_ID = Regex("[A-Za-z0-9-]{1,64}(#[0-9]{1,9})?")
        private val CUE_PATH = Regex(""".*#\d+""")

        fun isOriginId(id: String): Boolean = ORIGIN_ID.matches(id)

        /** The device behind an origin id. */
        fun deviceOf(origin: String): String = origin.substringBefore('#')

        /** As [CueVirtualSongs.backupPath] builds it: no audio file ends in `#3`. */
        private fun isCueTrack(path: String) = CUE_PATH.matches(path)

        /** [bundle] without the plays that came from [receiverId]; [legacy]: what an older version took from it. */
        fun forReceiver(bundle: SyncBundle, receiverId: String, legacy: SyncStats?): SyncBundle {
            val origins = bundle.origins ?: return bundle
            val (theirs, others) = origins.relayed.entries.partition { deviceOf(it.key) == receiverId }
            return bundle.copy(
                stats = theirs.fold(bundle.stats) { stats, (_, s) -> stats.without(s) },
                origins = origins.copy(
                    relayed = others.associate { it.key to it.value },
                    legacy = legacy?.rekeyed({ it }, ::maxOf)?.takeIf { it != SyncStats() },
                ),
            )
        }
    }
}

private inline fun SongCounters.combine(o: SongCounters, op: (Int, Int) -> Int) =
    SongCounters(op(plays, o.plays), op(skips, o.skips), op(restarts, o.restarts))

private inline fun <K, V> merged(a: Map<K, V>, b: Map<K, V>, op: (V, V) -> V): Map<K, V> {
    val out = LinkedHashMap(a)
    for ((k, v) in b) out[k] = out[k]?.let { op(it, v) } ?: v
    return out
}

private fun less(a: Int, b: Int) = (a - b).coerceAtLeast(0)

/** Only the counters (no dates), with songs renamed by [name] (null = left out) and zero entries dropped. */
private fun SyncStats.rekeyed(name: (String) -> String?, op: (Int, Int) -> Int): SyncStats {
    val out = LinkedHashMap<String, SongCounters>()
    for ((path, c) in songs) {
        val counters = c.copy(lastPlayedAtMs = null)
        if (counters == SongCounters()) continue
        val key = name(path) ?: continue
        out[key] = out[key]?.combine(counters, op) ?: counters
    }
    return SyncStats(
        songs = out, weekday = weekday.filterValues { it != 0 }, playlistPlays = playlistPlays.filterValues { it != 0 },
        completeListens = completeListens, shuffleSessions = shuffleSessions,
    )
}

/** Counter by counter; both sides hold counters only (see [rekeyed]). */
private fun SyncStats.combine(o: SyncStats, op: (Int, Int) -> Int) = SyncStats(
    songs = merged(songs, o.songs) { a, b -> a.combine(b, op) },
    weekday = merged(weekday, o.weekday, op),
    playlistPlays = merged(playlistPlays, o.playlistPlays, op),
    completeListens = op(completeListens, o.completeListens),
    shuffleSessions = op(shuffleSessions, o.shuffleSessions),
)

/** Never below zero; entries that reach zero are dropped. */
private fun SyncStats.minus(o: SyncStats): SyncStats = without(o).rekeyed({ it }, Int::plus)

/** Like [minus], but keeps every song and date: what an older receiver reads. */
private fun SyncStats.without(o: SyncStats): SyncStats = copy(
    songs = songs.mapValues { (path, c) ->
        o.songs[path]?.let { c.combine(it, ::less).copy(lastPlayedAtMs = c.lastPlayedAtMs) } ?: c
    },
    weekday = weekday.mapValues { (k, v) -> less(v, o.weekday[k] ?: 0) }.filterValues { it > 0 },
    playlistPlays = playlistPlays.mapValues { (k, v) -> less(v, o.playlistPlays[k] ?: 0) }.filterValues { it > 0 },
    completeListens = less(completeListens, o.completeListens),
    shuffleSessions = less(shuffleSessions, o.shuffleSessions),
)

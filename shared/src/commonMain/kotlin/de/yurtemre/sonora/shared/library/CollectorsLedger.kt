package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.ReplayGainSource
import de.yurtemre.sonora.shared.model.Song

/** Kinds of library health findings in the collector's ledger, in display order. */
enum class LedgerKind(val key: String) {
    Duplicates("dup"),
    SplitAlbums("split"),
    TrackGaps("gap"),
    MissingArtwork("art"),
    LowBitrate("bitrate"),
    NoReplayGain("rg"),
}

/**
 * One thing the ledger noticed. [key] is stable across rescans (built from tags or paths, never from row ids)
 * so an "ignore" survives a library refresh.
 *
 * [subject] is the song title (duplicates, per-song kinds) or the album name (split albums, track gaps);
 * [artist] is the song or album artist; [details] is kind specific: split albums list the differing album artists
 * (or folder names), track gaps list the missing track labels, low bitrate holds the kbps as a single entry.
 */
data class LedgerFinding(
    val kind: LedgerKind,
    val key: String,
    val subject: String,
    val artist: String,
    val songs: List<Song>,
    val details: List<String> = emptyList(),
    /** Split albums only: [details] are folder names rather than album artists. */
    val byFolder: Boolean = false,
)

/** Result of one full pass over the library, before ignores are applied. */
data class LedgerScan(
    val songCount: Int,
    val lyricsCount: Int,
    val findings: List<LedgerFinding>,
    /** Songs whose ReplayGain comes from the on-device loudness scan rather than a tag. */
    val computedGainCount: Int = 0,
) {
    /** Share of songs with known lyrics, 0..100 (0 for an empty library). */
    val lyricsPercent: Int get() = if (songCount == 0) 0 else (lyricsCount * 100L / songCount).toInt()

    fun visible(ignored: Set<String>): LedgerReport {
        val shown = findings.filter { it.key !in ignored }
        return LedgerReport(
            songCount = songCount,
            lyricsCount = lyricsCount,
            findings = shown.groupBy { it.kind },
            ignoredCount = findings.size - shown.size,
            computedGainCount = computedGainCount,
        )
    }
}

/** A scan with the user's ignored findings removed. */
data class LedgerReport(
    val songCount: Int,
    val lyricsCount: Int,
    val findings: Map<LedgerKind, List<LedgerFinding>>,
    val ignoredCount: Int,
    val computedGainCount: Int = 0,
) {
    val lyricsPercent: Int get() = if (songCount == 0) 0 else (lyricsCount * 100L / songCount).toInt()
    val total: Int get() = findings.values.sumOf { it.size }
    fun of(kind: LedgerKind): List<LedgerFinding> = findings[kind].orEmpty()
}

/**
 * Collector's ledger rules: pure functions over the songs list, no IO. Everything is read-only; the screen only
 * points at problems. Run [scan] off the main thread; it is linear apart from sorting inside groups.
 */
object CollectorsLedger {
    const val DUPLICATE_TOLERANCE_MS = 2_000L
    const val LOW_BITRATE_KBPS = 128

    /** Gaps beyond this track number are ignored (bogus tags such as 9999). */
    private const val MAX_TRACK = 200

    private val discFolder = Regex("""^(cd|disc|disk)\s*[-_ ]?\d+\b.*""", RegexOption.IGNORE_CASE)

    fun scan(songs: List<Song>): LedgerScan = LedgerScan(
        songCount = songs.size,
        lyricsCount = songs.count { it.hasLyrics },
        findings = duplicates(songs) + splitAlbums(songs) + trackGaps(songs) +
            missingArtwork(songs) + lowBitrate(songs) + noReplayGain(songs),
        computedGainCount = songs.count { it.replayGain?.source == ReplayGainSource.Computed },
    )

    private fun norm(s: String) = s.trim().lowercase()

    /** Same title and artist and a duration within [DUPLICATE_TOLERANCE_MS] of the shortest copy in the cluster. */
    fun duplicates(songs: List<Song>): List<LedgerFinding> {
        val byTitle = songs.filter { it.title.isNotBlank() }.groupBy { norm(it.title) to norm(it.artist) }
        val out = ArrayList<LedgerFinding>()
        for ((id, group) in byTitle) {
            if (group.size < 2) continue
            val sorted = group.sortedBy { it.durationMs }
            var cluster = ArrayList<Song>()
            fun flush() {
                if (cluster.size >= 2) {
                    val first = cluster.first()
                    out += LedgerFinding(
                        LedgerKind.Duplicates, "dup:${id.first}|${id.second}|${first.durationMs / 1000}",
                        first.title.trim(), first.artist.trim(), cluster.sortedBy { it.filePath },
                    )
                }
                cluster = ArrayList()
            }
            for (s in sorted) {
                if (cluster.isNotEmpty() && s.durationMs - cluster.first().durationMs > DUPLICATE_TOLERANCE_MS) flush()
                cluster.add(s)
            }
            flush()
        }
        return out.sortedWith(compareBy({ it.subject.lowercase() }, { it.key }))
    }

    /** Parent folder, with a trailing "CD 2" / "Disc 1" folder folded into its parent so multi-disc rips don't count. */
    internal fun albumDir(path: String): String {
        val parts = path.replace('\\', '/').split('/').dropLast(1)
        val folded = if (parts.size > 1 && discFolder.matches(parts.last().trim())) parts.dropLast(1) else parts
        return folded.joinToString("/")
    }

    /** One album name that the library shows as several albums: different album artists, or different folders. */
    fun splitAlbums(songs: List<Song>): List<LedgerFinding> {
        val byName = songs.filter { it.album.isNotBlank() && it.album.trim() != "Unknown Album" }
            .groupBy { norm(it.album) }
        val out = ArrayList<LedgerFinding>()
        for ((name, group) in byName) {
            if (group.size < 2) continue
            val artists = group.map { AlbumGrouper.albumArtistOf(it) }.distinctBy { it.lowercase() }
            val dirs = group.map { albumDir(it.filePath) }.distinct()
            val byFolder = artists.size <= 1
            val details = when {
                !byFolder -> artists.sortedBy { it.lowercase() }
                dirs.size > 1 -> dirs.map { it.substringAfterLast('/').ifEmpty { it } }.sorted()
                else -> continue
            }
            out += LedgerFinding(
                LedgerKind.SplitAlbums, "split:$name", group.first().album.trim(),
                artists.first(), group.sortedBy { it.filePath }, details, byFolder,
            )
        }
        return out.sortedBy { it.subject.lowercase() }
    }

    /** Albums (as the library groups them) whose track numbers skip: 1, 2, 4 misses 3. */
    fun trackGaps(songs: List<Song>): List<LedgerFinding> {
        val out = ArrayList<LedgerFinding>()
        for (album in AlbumGrouper.build(songs)) {
            val numbered = album.songs.filter { (it.trackNumber ?: 0) in 1..MAX_TRACK }
            if (numbered.size < 2) continue
            val discs = numbered.groupBy { it.discNumber ?: 1 }.toSortedMap()
            val missing = ArrayList<String>()
            for ((disc, tracks) in discs) {
                val have = tracks.map { it.trackNumber!! }.toSet()
                for (n in 1..have.max()) if (n !in have) missing += if (discs.size > 1) "$disc/$n" else "$n"
            }
            if (missing.isEmpty()) continue
            out += LedgerFinding(
                LedgerKind.TrackGaps, "gap:${album.key()}", album.name, album.artist, album.songs, missing,
            )
        }
        return out
    }

    fun missingArtwork(songs: List<Song>): List<LedgerFinding> =
        perSong(songs, LedgerKind.MissingArtwork) { it.artworkPath.isNullOrBlank() }

    /** Only songs with a known bitrate; MediaStore reports bps, tags sometimes kbps, so both are normalised. */
    fun lowBitrate(songs: List<Song>): List<LedgerFinding> =
        perSong(songs, LedgerKind.LowBitrate, { listOf(kbps(it).toString()) }) {
            val k = kbps(it)
            k in 1 until LOW_BITRATE_KBPS
        }

    /**
     * Songs the ReplayGain scan has read that carry no gain tag and have no computed loudness either; unscanned songs
     * are unknown, not flagged. A computed gain counts as covered (the scan result is shown as "computed", see
     * [LedgerScan.computedGainCount]).
     */
    fun noReplayGain(songs: List<Song>): List<LedgerFinding> =
        perSong(songs, LedgerKind.NoReplayGain) {
            val rg = it.replayGain
            it.replayGainScanned && rg?.source != ReplayGainSource.Computed && (rg == null ||
                (rg.trackGain == null && rg.albumGain == null && rg.trackPeak == null && rg.albumPeak == null))
        }

    private fun kbps(s: Song): Int {
        val b = s.bitrate ?: return 0
        return if (b >= 10_000) b / 1000 else b
    }

    private fun perSong(
        songs: List<Song>,
        kind: LedgerKind,
        details: (Song) -> List<String> = { emptyList() },
        matches: (Song) -> Boolean,
    ): List<LedgerFinding> = songs.filter { matches(it) }
        .map { LedgerFinding(kind, "${kind.key}:${it.filePath}", it.title, it.artist, listOf(it), details(it)) }
        .sortedWith(compareBy({ it.artist.lowercase() }, { it.subject.lowercase() }))
}

package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.ReplayGainSource
import de.yurtemre.sonora.shared.model.Song
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Kinds of library health findings in the collector's ledger, in display order. */
enum class LedgerKind(val key: String) {
    Duplicates("dup"),
    SplitAlbums("split"),
    TrackGaps("gap"),
    MissingArtwork("art"),
    LowBitrate("bitrate"),
    NoReplayGain("rg"),
}

/** Signal keys stored in [LedgerFinding.details] for [LedgerKind.Duplicates] findings. */
object DuplicateSignal {
    const val EXACT_FILE = "exact_file"
    const val METADATA_DURATION = "metadata_duration"
    const val SAME_ALBUM = "same_album"
    const val LOUDNESS = "loudness"
    const val TEMPO = "tempo"
}

/**
 * One thing the ledger noticed. [key] is stable across rescans (built from tags or paths, never from row ids)
 * so an "ignore" survives a library refresh.
 *
 * [subject] is the song title (duplicates, per-song kinds) or the album name (split albums, track gaps);
 * [artist] is the song or album artist; [details] is kind specific: duplicates list [DuplicateSignal] keys explaining
 * why copies matched, split albums list the differing album artists (or folder names), track gaps list the missing
 * track labels, low bitrate holds the kbps as a single entry.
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
    const val DUPLICATE_LUFS_TOLERANCE = 4.0
    const val DUPLICATE_BPM_TOLERANCE_RATIO = 0.05
    const val DUPLICATE_MIN_BPM_CONFIDENCE = 0.5
    const val DUPLICATE_ENERGY_TOLERANCE = 0.35
    const val LOW_BITRATE_KBPS = 128

    /** Gaps beyond this track number are ignored (bogus tags such as 9999). */
    private const val MAX_TRACK = 200

    private val discFolder = Regex("""^(cd|disc|disk)\s*[-_ ]?\d+\b.*""", RegexOption.IGNORE_CASE)

    /** [files]: where duplicates are looked for, podcasts included; the rest is about the music in [songs]. */
    fun scan(songs: List<Song>, fileHashes: Map<Long, String> = emptyMap(), files: List<Song> = songs): LedgerScan = LedgerScan(
        songCount = songs.size,
        lyricsCount = songs.count { it.hasLyrics },
        findings = duplicates(files, fileHashes) + splitAlbums(songs) + trackGaps(songs) +
            missingArtwork(songs) + lowBitrate(songs) + noReplayGain(songs),
        computedGainCount = songs.count { it.replayGain?.source == ReplayGainSource.Computed },
    )

    private fun norm(s: String) = s.trim().lowercase()

    /**
     * Multi-signal duplicate detection:
     * 1. Exact file content matches from [fileHashes] (catches byte-identical copies even if renamed or retagged).
     * 2. Metadata + duration + audio-analysis matches: same title, same known artist, duration within
     *    [DUPLICATE_TOLERANCE_MS], and no conflicting on-device loudness (EBU R128), tempo (BPM), or energy analysis.
     *
     * Overlapping exact-file and metadata groups are merged so no song is listed twice. Each finding's [LedgerFinding.details]
     * records the [DuplicateSignal] keys that matched.
     */
    fun duplicates(songs: List<Song>, fileHashes: Map<Long, String> = emptyMap()): List<LedgerFinding> {
        // Union-Find over song indices to merge exact-file clusters and metadata+audio clusters cleanly.
        val n = songs.size
        if (n < 2) return emptyList()
        val parent = IntArray(n) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            var c = x
            while (c != r) {
                val next = parent[c]
                parent[c] = r
                c = next
            }
            return r
        }
        val members = HashMap<Int, MutableList<Int>>()
        fun membersOf(root: Int): List<Int> = members[root] ?: listOf(root)
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra == rb) return
            val ma = members.remove(ra) ?: mutableListOf(ra)
            val mb = members.remove(rb) ?: mutableListOf(rb)
            if (ma.size <= mb.size) {
                mb.addAll(ma)
                members[rb] = mb
                parent[ra] = rb
            } else {
                ma.addAll(mb)
                members[ra] = ma
                parent[rb] = ra
            }
        }

        val exactPairMatched = BooleanArray(n)
        val metaPairMatched = BooleanArray(n)

        // 1. Exact content hash matches (independent of filename / title / artist tags).
        if (fileHashes.isNotEmpty()) {
            val byHash = HashMap<String, MutableList<Int>>()
            for (i in songs.indices) {
                val h = fileHashes[songs[i].id]?.takeIf { it.isNotBlank() } ?: continue
                byHash.getOrPut(h) { ArrayList() }.add(i)
            }
            for (indices in byHash.values) {
                if (indices.size < 2) continue
                val first = indices[0]
                exactPairMatched[first] = true
                for (k in 1 until indices.size) {
                    exactPairMatched[indices[k]] = true
                    union(first, indices[k])
                }
            }
        }

        // 2. Metadata + duration + audio-analysis verification.
        val byTitle = HashMap<Pair<String, String>, MutableList<Int>>()
        for (i in songs.indices) {
            val s = songs[i]
            if (s.title.isBlank() || Placeholders.isUnknownArtist(s.artist) || s.durationMs <= 0L) continue
            byTitle.getOrPut(norm(s.title) to norm(s.artist)) { ArrayList() }.add(i)
        }
        for (indices in byTitle.values) {
            if (indices.size < 2) continue
            val sorted = indices.sortedBy { songs[it].durationMs }
            var cluster = ArrayList<Int>()
            fun flush() {
                if (cluster.size >= 2) {
                    // Partition cluster by audio-analysis compatibility so distinct recordings (e.g. live vs studio)
                    // with different loudness/tempo/energy are not merged together, even transitively via an unscanned track.
                    for (aPos in cluster.indices) {
                        val aIdx = cluster[aPos]
                        for (bPos in aPos + 1 until cluster.size) {
                            val bIdx = cluster[bPos]
                            val ra = find(aIdx)
                            val rb = find(bIdx)
                            if (ra == rb) {
                                if (audioCompatible(songs[aIdx], songs[bIdx])) {
                                    metaPairMatched[aIdx] = true
                                    metaPairMatched[bIdx] = true
                                }
                                continue
                            }
                            val compA = membersOf(ra)
                            val compB = membersOf(rb)
                            val allCompatible = compA.all { x -> compB.all { y -> audioCompatible(songs[x], songs[y]) } }
                            if (allCompatible) {
                                metaPairMatched[aIdx] = true
                                metaPairMatched[bIdx] = true
                                union(ra, rb)
                            }
                        }
                    }
                }
                cluster = ArrayList()
            }
            for (idx in sorted) {
                if (cluster.isNotEmpty() && songs[idx].durationMs - songs[cluster.first()].durationMs > DUPLICATE_TOLERANCE_MS) {
                    flush()
                }
                cluster.add(idx)
            }
            flush()
        }

        val components = HashMap<Int, MutableList<Int>>()
        for (i in songs.indices) {
            if (exactPairMatched[i] || metaPairMatched[i]) {
                components.getOrPut(find(i)) { ArrayList() }.add(i)
            }
        }

        val out = ArrayList<LedgerFinding>()
        for (indices in components.values) {
            if (indices.size < 2) continue
            val group = indices.map { songs[it] }.sortedBy { it.filePath }
            val hasExact = indices.any { exactPairMatched[it] }
            val hasMeta = indices.any { metaPairMatched[it] }
            val signals = buildDuplicateSignals(group, hasExact = hasExact, hasMeta = hasMeta)
            val rep = group.minBy { it.durationMs }
            val key = if (hasMeta) {
                "dup:${norm(rep.title)}|${norm(rep.artist)}|${rep.durationMs / 1000}"
            } else {
                val hash = indices.firstNotNullOfOrNull { fileHashes[songs[it].id] }.orEmpty()
                "dup:hash:$hash"
            }
            val subject = rep.title.trim().ifEmpty { rep.filePath.substringAfterLast('/') }
            val artist = if (Placeholders.isUnknownArtist(rep.artist)) "" else rep.artist.trim()
            out += LedgerFinding(LedgerKind.Duplicates, key, subject, artist, group, signals)
        }
        return out.sortedWith(compareBy({ it.subject.lowercase() }, { it.key }))
    }

    /** True when two tracks have no conflicting on-device loudness, tempo, or energy analysis. */
    internal fun audioCompatible(a: Song, b: Song): Boolean {
        val lufsA = a.r128.takeIf { it.state == R128Info.STATE_DONE }?.trackLufs
        val lufsB = b.r128.takeIf { it.state == R128Info.STATE_DONE }?.trackLufs
        if (lufsA != null && lufsB != null && abs(lufsA - lufsB) > DUPLICATE_LUFS_TOLERANCE) return false

        if (a.analysis.isDone && b.analysis.isDone) {
            val bpmA = a.analysis.bpm?.takeIf { a.analysis.bpmConfidence >= DUPLICATE_MIN_BPM_CONFIDENCE && it > 0.0 }
            val bpmB = b.analysis.bpm?.takeIf { b.analysis.bpmConfidence >= DUPLICATE_MIN_BPM_CONFIDENCE && it > 0.0 }
            if (bpmA != null && bpmB != null && !bpmsMatch(bpmA, bpmB)) return false

            val energyA = a.analysis.energy
            val energyB = b.analysis.energy
            if (energyA != null && energyB != null && abs(energyA - energyB) > DUPLICATE_ENERGY_TOLERANCE) return false
        }
        return true
    }

    /** True when [a] and [b] are within [DUPLICATE_BPM_TOLERANCE_RATIO] (allowing half/double-time octave matches). */
    private fun bpmsMatch(a: Double, b: Double): Boolean {
        val hi = max(a, b)
        val lo = min(a, b)
        val ratio = hi / lo
        return abs(ratio - 1.0) <= DUPLICATE_BPM_TOLERANCE_RATIO ||
            abs(ratio - 2.0) <= DUPLICATE_BPM_TOLERANCE_RATIO * 2.0
    }

    private fun buildDuplicateSignals(group: List<Song>, hasExact: Boolean, hasMeta: Boolean): List<String> = buildList {
        if (hasExact) add(DuplicateSignal.EXACT_FILE)
        if (hasMeta) add(DuplicateSignal.METADATA_DURATION)
        val albums = group.mapNotNull { it.album.trim().takeUnless(Placeholders::isUnknownAlbum)?.lowercase() }
        if (albums.size >= 2 && albums.distinct().size == 1) add(DuplicateSignal.SAME_ALBUM)
        val lufs = group.mapNotNull { it.r128.takeIf { r -> r.state == R128Info.STATE_DONE }?.trackLufs }
        if (lufs.size >= 2 && (lufs.max() - lufs.min()) <= DUPLICATE_LUFS_TOLERANCE) add(DuplicateSignal.LOUDNESS)
        val bpms = group.mapNotNull {
            it.analysis.takeIf { an -> an.isDone && an.bpmConfidence >= DUPLICATE_MIN_BPM_CONFIDENCE }
                ?.bpm?.takeIf { b -> b > 0.0 }
        }
        if (bpms.size >= 2 && bpms.all { bpmsMatch(bpms.first(), it) }) add(DuplicateSignal.TEMPO)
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

package de.yurtemre.sonora.shared.metadata

import de.yurtemre.sonora.shared.library.FileOutcome
import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.library.BatchReport
import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.repo.api.Clock
import kotlinx.serialization.Serializable

/** Why a batch lookup run ended. */
@Serializable
enum class RunEnd {
    Finished,

    /** The owner tapped Stop. */
    Stopped,

    /** The Online features or Metadata lookup switch was off when the next album came up; nothing was sent. */
    Disabled,

    /** MusicBrainz failed [BatchAlbumLookup.MAX_FAILURES_IN_A_ROW] albums in a row. */
    Failed,
}

/**
 * A batch lookup the owner started (D-118), persisted before and after every album so a killed run resumes at
 * [position], the next album of [queue] (album keys, [AlbumGroup.key]) that has not been looked up yet. [id] tells
 * runs apart, so a worker of an older run can never overwrite a newer or stopped one
 * ([AlbumReviewStore.saveRunIfCurrent]).
 */
@Serializable
data class AlbumLookupRun(
    val queue: List<String>,
    val id: String = "",
    val position: Int = 0,
    val found: Int = 0,
    val noMatch: Int = 0,
    val failed: Int = 0,
    val failedInARow: Int = 0,
    /** Tries for the album at [position] that ended with an unreachable or failing server. */
    val waits: Int = 0,
    /** Albums that already gave way to the others because of that. */
    val putBack: Set<String> = emptySet(),
    /** Null while the run is going (running or waiting for its network); set once it ended. */
    val end: RunEnd? = null,
) {
    val active: Boolean get() = end == null
    val total: Int get() = queue.size
    val done: Int get() = position.coerceAtMost(queue.size)
    val remaining: Int get() = queue.size - done
}

/** App-private storage of the review list and the run cursor. Not in backups; cleared by the data wipe. */
interface AlbumReviewStore {
    fun all(): List<AlbumReview>
    fun get(key: String): AlbumReview?

    /** Saves [review] (replacing one with the same key) and its 250 px cover preview, if any. */
    fun put(review: AlbumReview, thumb: ByteArray? = null)
    fun thumb(key: String): ByteArray?
    fun remove(key: String)
    fun run(): AlbumLookupRun?

    /** Replaces the stored run unconditionally: only the owner's Start, Stop and dismiss do this. */
    fun saveRun(run: AlbumLookupRun?)

    /**
     * Compare and save, atomically: writes [run] only while the stored run is still active and has the same id, and
     * returns whether it did. The lookup loop saves only this way, so a Stop or a newer Start always wins.
     */
    fun saveRunIfCurrent(run: AlbumLookupRun): Boolean
    fun clear()
}

fun AlbumReviewStore.setStatus(key: String, status: ReviewStatus) {
    val r = get(key) ?: return
    if (r.status != status) put(r.copy(status = status), thumb(key))
}

/**
 * The owner picked [cover] among the row's front covers (D-124): it replaces the chosen one, with its 250 px preview
 * [thumb], and is what Apply and *Apply N selected* download. Returns false, changing nothing, when the row is gone, no
 * longer waits for review, or does not offer that cover (e.g. it was looked up again meanwhile).
 */
fun AlbumReviewStore.chooseCover(key: String, cover: CoverImage, thumb: ByteArray): Boolean {
    val r = get(key) ?: return false
    if (!r.open || cover !in r.covers) return false
    put(r.copy(coverImageUrl = cover.imageUrl), thumb)
    return true
}

/**
 * Batch album lookup (D-118, roadmap 61): the candidate rule, one album's lookup and the resumable run loop. Every
 * request goes through [MusicBrainzClient] and so through `OnlineClient` (gate, User-Agent, the shared 1 req/s
 * musicbrainz/coverartarchive budget, backoff, cache). Nothing here writes tags, embeds art or saves `folder.jpg`:
 * results only wait in the [AlbumReviewStore] until the owner reviews each album.
 */
class BatchAlbumLookup(
    private val client: MusicBrainzClient,
    private val store: AlbumReviewStore,
    private val clock: Clock,
) {
    sealed interface Step {
        data class Stored(val review: AlbumReview) : Step
        /** A wrong or unreadable answer; nothing stored, the album is tried again in a later run. */
        data object Failed : Step

        /** Host paused, throttling or no network: nothing stored and the cursor stays, the job retries later. */
        data object Unavailable : Step
        data object Disabled : Step
    }

    /**
     * Looks one album up: search and rank (1 request); the best release's track list when it is Strong or Good (1), and
     * the next one's while the songs turn out to be another record's (1 each, D-135), so Weezer's blue album is not
     * taken for the green one; passed over releases move to the end of the list as Weak;
     * when the album has no art, the cover index and a 250 px preview of the first front cover (2, `CoverArt` switch); the
     * other front covers are only listed, their previews wait until the owner opens the choice. A Weak best match, no
     * result or only other records are stored as No match with the ranked list kept. A failed search, track list or
     * cover index stores nothing (the album is looked up again later); so does a paused or unreachable host ([Step.Unavailable]).
     */
    suspend fun lookUp(album: AlbumGroup, runId: String? = null): Step {
        val name = album.name.takeUnless { Placeholders.isUnknownAlbum(it) }.orEmpty()
        val artist = album.artist.takeUnless { Placeholders.isUnknownArtist(it) }.orEmpty()
        val local = album.localTracks()
        val ranked = when (val r = client.searchReleases(name, artist)) {
            is MbReleaseSearchResult.Found -> AlbumLookup.rank(r.releases, name, artist, local.size)
            MbReleaseSearchResult.NotFound -> emptyList()
            MbReleaseSearchResult.Failed -> return Step.Failed
            MbReleaseSearchResult.Unavailable -> return Step.Unavailable
            MbReleaseSearchResult.Disabled -> return Step.Disabled
        }
        val base = AlbumReview(
            key = album.key(), albumName = album.name, albumArtist = album.artist,
            songIds = AlbumReview.sortedIds(album), status = ReviewStatus.NoMatch,
            choices = ranked.map(StoredRelease::of), lookedUpAtMs = clock.nowMs(), runId = runId,
        )
        val otherRecords = ArrayList<ScoredRelease>()
        var best: ScoredRelease? = null
        var tracks: List<StoredTrack>? = null
        for (candidate in ranked.filter { it.quality != MatchQuality.Weak }) {
            val list = when (val t = client.loadTracklist(candidate.release.mbid)) {
                is MbTracklistResult.Found -> t.tracklist.tracks
                MbTracklistResult.NotFound -> null
                MbTracklistResult.Failed -> return Step.Failed
                MbTracklistResult.Unavailable -> return Step.Unavailable
                MbTracklistResult.Disabled -> return Step.Disabled
            }
            val match = list?.let { AlbumLookup.matchTracks(local, it) }
            if (match is TrackMatch.TitlesDiffer) {
                otherRecords += candidate.copy(quality = MatchQuality.Weak)
                continue
            }
            best = candidate
            tracks = list?.map { StoredTrack(it.disc, it.position, it.title) }
            break
        }
        val passed = otherRecords.mapTo(HashSet()) { it.release.mbid }
        val choices = (listOfNotNull(best) + ranked.filter { it != best && it.release.mbid !in passed } + otherRecords).map(StoredRelease::of)
        if (best == null) {
            val none = base.copy(choices = if (passed.isEmpty()) base.choices else choices)
            store.put(none)
            return Step.Stored(none)
        }
        var covers = emptyList<CoverImage>()
        var thumb: ByteArray? = null
        if (album.songs.all { it.artworkPath.isNullOrBlank() }) {
            when (val found = client.findCovers(best.release.mbid)) {
                is CoverArtResult.Found -> {
                    covers = found.images
                    thumb = (client.fetchImage(covers.first().thumbUrl) as? ImageResult.Ok)?.bytes
                }
                CoverArtResult.Failed -> return Step.Failed
                CoverArtResult.Unavailable -> return Step.Unavailable
                // No cover, or the Cover art switch is off: tag matches are still found.
                CoverArtResult.NotFound, CoverArtResult.Disabled -> Unit
            }
        }
        val review = base.copy(status = ReviewStatus.Pending, choices = choices, tracks = tracks, coverImageUrl = covers.firstOrNull()?.imageUrl, covers = covers)
        store.put(review, thumb)
        return Step.Stored(review)
    }

    /**
     * Works through [start] from its cursor, one album at a time, saving each result and then the advanced cursor. An
     * album stored just before a kill is skipped on resume (and counted, when this run stored it); albums that left the
     * library or are already in the review list are skipped without a request. [onProgress] gets every saved state.
     *
     * Returns the run still active when [shouldStop] said so or the host is unavailable (the cursor stays on that
     * album, so the job can retry later; after some tries it lets the other albums go first); cancellation leaves the last saved state as it was. Every save is a compare
     * and save on the run id: once the owner stopped this run or started another, the stored run is returned instead.
     */
    suspend fun run(
        start: AlbumLookupRun,
        albums: Map<String, AlbumGroup>,
        shouldStop: () -> Boolean = { false },
        onProgress: (AlbumLookupRun) -> Unit = {},
    ): AlbumLookupRun {
        var s = start
        if (!s.active) return s
        while (s.position < s.queue.size) {
            if (shouldStop()) return s
            superseded(s)?.let { return it }
            val key = s.queue[s.position]
            val album = albums[key]
            val existing = store.get(key)
            if (existing != null) {
                // Saved just before a kill, before the cursor moved: count it once.
                if (s.id.isNotEmpty() && existing.runId == s.id) s = s.counting(existing.status)
            } else if (album != null) {
                when (val step = lookUp(album, s.id.ifEmpty { null })) {
                    is Step.Stored -> s = s.counting(step.review.status).copy(failedInARow = 0)
                    Step.Failed -> {
                        s = s.copy(failed = s.failed + 1, failedInARow = s.failedInARow + 1)
                        if (s.failedInARow >= MAX_FAILURES_IN_A_ROW) {
                            return save(s.copy(position = s.position + 1, end = RunEnd.Failed), onProgress)
                        }
                    }
                    Step.Unavailable -> {
                        val more = s.position < s.queue.lastIndex
                        s = when {
                            // The server may only fail for this one album: let the others go first, once.
                            s.waits + 1 >= WAITS_BEFORE_OTHERS && more && key !in s.putBack ->
                                s.copy(queue = s.queue - key + key, putBack = s.putBack + key, waits = 0)
                            s.waits + 1 >= WAITS_BEFORE_GIVING_UP ->
                                s.copy(position = s.position + 1, failed = s.failed + 1, waits = 0)
                            else -> return save(s.copy(waits = s.waits + 1), onProgress)
                        }
                        s = save(s, onProgress)
                        if (!s.active || s.id != start.id) return s
                        continue
                    }
                    Step.Disabled -> return save(s.copy(end = RunEnd.Disabled), onProgress)
                }
            }
            s = save(s.copy(position = s.position + 1, waits = 0), onProgress)
            if (!s.active || s.id != start.id) return s
        }
        return save(s.copy(end = RunEnd.Finished), onProgress)
    }

    private fun AlbumLookupRun.counting(status: ReviewStatus) = copy(
        found = found + if (status == ReviewStatus.Pending) 1 else 0,
        noMatch = noMatch + if (status == ReviewStatus.NoMatch) 1 else 0,
    )

    /** The stored run when it is no longer this active run (stopped, or replaced by a newer Start); a stop always wins. */
    private fun superseded(s: AlbumLookupRun): AlbumLookupRun? {
        val stored = store.run() ?: return null
        return stored.takeIf { !it.active || it.id != s.id }
    }

    private fun save(s: AlbumLookupRun, onProgress: (AlbumLookupRun) -> Unit): AlbumLookupRun {
        val saved = if (store.saveRunIfCurrent(s)) s else store.run()?.takeIf { it.id != s.id || !it.active } ?: s.copy(end = RunEnd.Stopped)
        onProgress(saved)
        return saved
    }

    companion object {
        const val MAX_FAILURES_IN_A_ROW = 3

        /** Tries (with a growing wait between them) before an album the server fails on goes to the end of the run. */
        const val WAITS_BEFORE_OTHERS = 3

        /** Tries, there, before it counts as failed: hours, so that a server that is down for a while costs nothing. */
        const val WAITS_BEFORE_GIVING_UP = 8

        /**
         * Albums to look up, grouped as the Albums tab groups them. By default only albums that miss something: no
         * artwork on any track, no year on any track, or a blank or unknown album artist (the album's resolved artist,
         * so the album-artist tag falling back to the track artist, as in [AlbumGrouper]); [includeAll] takes every
         * album. Left out: albums without a name, albums already in the review list (any status), and albums whose
         * songs are exactly those of an applied or skipped row (Apply may have renamed the album, changing its key).
         */
        fun candidates(albums: List<AlbumGroup>, includeAll: Boolean, reviews: List<AlbumReview>): List<AlbumGroup> {
            val keys = reviews.mapTo(HashSet()) { it.key }
            val closed = reviews.filter { it.status == ReviewStatus.Applied || it.status == ReviewStatus.Skipped }
                .mapTo(HashSet()) { it.songIds }
            return albums.filter { a ->
                !Placeholders.isUnknownAlbum(a.name) && a.songs.isNotEmpty() && a.key() !in keys &&
                    AlbumReview.sortedIds(a) !in closed && (includeAll || missesSomething(a))
            }
        }

        fun missesSomething(a: AlbumGroup): Boolean =
            a.songs.all { it.artworkPath.isNullOrBlank() } ||
                a.songs.all { (it.year ?: 0) <= 0 } ||
                Placeholders.isUnknownArtist(a.artist)

        /** A rough time left in whole minutes (at least 1): about three requests a second-spaced album, plus covers. */
        fun minutesLeft(remaining: Int): Int = ((remaining * SECONDS_PER_ALBUM + 59) / 60).coerceAtLeast(1)

        private const val SECONDS_PER_ALBUM = 4

        /**
         * True when the batch tag write that Apply opened really did everything asked: no file failed or was skipped
         * (every library row updated too), the `folder.jpg` was saved when one was requested, and at least one file or
         * the `folder.jpg` was written. Only then is the row marked applied; a closed preview never reaches this,
         * because the sheet reports only after its confirm.
         */
        fun applied(report: BatchReport, folderRequested: Boolean, folderSaved: Boolean): Boolean =
            report.entries.all { it.outcome == FileOutcome.Written } &&
                (!folderRequested || folderSaved) &&
                (report.entries.isNotEmpty() || folderSaved)
    }
}

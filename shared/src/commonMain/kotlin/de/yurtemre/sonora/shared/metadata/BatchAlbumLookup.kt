package de.yurtemre.sonora.shared.metadata

import de.yurtemre.sonora.shared.library.FileOutcome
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
 * [position], the next album of [queue] (album keys, [AlbumGroup.key]) that has not been looked up yet.
 */
@Serializable
data class AlbumLookupRun(
    val queue: List<String>,
    val position: Int = 0,
    val found: Int = 0,
    val noMatch: Int = 0,
    val failed: Int = 0,
    val failedInARow: Int = 0,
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
    fun saveRun(run: AlbumLookupRun?)
    fun clear()
}

fun AlbumReviewStore.setStatus(key: String, status: ReviewStatus) {
    val r = get(key) ?: return
    if (r.status != status) put(r.copy(status = status), thumb(key))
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
        data object Failed : Step
        data object Disabled : Step
    }

    /**
     * Looks one album up: search and rank (1 request); the best release's track list when it is Strong or Good (1);
     * when the album has no art, the cover index and a 250 px preview (2, `CoverArt` switch). A Weak best match or no
     * result is stored as No match with the ranked list kept. A failed search stores nothing (looked up again later).
     */
    suspend fun lookUp(album: AlbumGroup): Step {
        val name = album.name.takeUnless { Placeholders.isUnknownAlbum(it) }.orEmpty()
        val artist = album.artist.takeUnless { Placeholders.isUnknownArtist(it) }.orEmpty()
        val local = album.localTracks()
        val ranked = when (val r = client.searchReleases(name, artist)) {
            is MbReleaseSearchResult.Found -> AlbumLookup.rank(r.releases, name, artist, local.size)
            MbReleaseSearchResult.NotFound -> emptyList()
            MbReleaseSearchResult.Failed -> return Step.Failed
            MbReleaseSearchResult.Disabled -> return Step.Disabled
        }
        val base = AlbumReview(
            key = album.key(), albumName = album.name, albumArtist = album.artist,
            songIds = AlbumReview.sortedIds(album), status = ReviewStatus.NoMatch,
            choices = ranked.map(StoredRelease::of), lookedUpAtMs = clock.nowMs(),
        )
        val best = ranked.firstOrNull()
        if (best == null || best.quality == MatchQuality.Weak) return Step.Stored(base).also { store.put(base) }

        val tracks = when (val t = client.loadTracklist(best.release.mbid)) {
            is MbTracklistResult.Found -> t.tracklist.tracks.map { StoredTrack(it.disc, it.position, it.title) }
            MbTracklistResult.Disabled -> return Step.Disabled
            else -> null
        }
        var imageUrl: String? = null
        var thumb: ByteArray? = null
        if (album.songs.all { it.artworkPath.isNullOrBlank() }) {
            val covers = client.findCovers(best.release.mbid)
            if (covers is CoverArtResult.Found) {
                val front = covers.images.first()
                imageUrl = front.imageUrl
                thumb = (client.fetchImage(front.thumbUrl) as? ImageResult.Ok)?.bytes
            }
        }
        val review = base.copy(status = ReviewStatus.Pending, tracks = tracks, coverImageUrl = imageUrl)
        store.put(review, thumb)
        return Step.Stored(review)
    }

    /**
     * Works through [run] from its cursor, one album at a time, saving each result and then the advanced cursor (an
     * album stored just before a kill is skipped on resume because it is already in the list). Albums that left the
     * library or are already in the review list are skipped without a request. [onProgress] gets every saved state.
     * Stops early, still active, when [shouldStop] says so; cancellation leaves the last saved state as it was. A run
     * the owner stopped meanwhile (the stored run has ended) is never overwritten.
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
            stoppedElsewhere()?.let { return it }
            val key = s.queue[s.position]
            val album = albums[key]
            if (album != null && store.get(key) == null) {
                when (val step = lookUp(album)) {
                    is Step.Stored -> s = s.copy(
                        found = s.found + if (step.review.status == ReviewStatus.Pending) 1 else 0,
                        noMatch = s.noMatch + if (step.review.status == ReviewStatus.NoMatch) 1 else 0,
                        failedInARow = 0,
                    )
                    Step.Failed -> {
                        s = s.copy(failed = s.failed + 1, failedInARow = s.failedInARow + 1)
                        if (s.failedInARow >= MAX_FAILURES_IN_A_ROW) {
                            s = s.copy(position = s.position + 1, end = RunEnd.Failed)
                            return save(s, onProgress)
                        }
                    }
                    Step.Disabled -> {
                        return save(s.copy(end = RunEnd.Disabled), onProgress)
                    }
                }
            }
            s = save(s.copy(position = s.position + 1), onProgress)
            if (!s.active) return s
        }
        return save(s.copy(end = RunEnd.Finished), onProgress)
    }

    /** The stored run when the owner stopped it while an album was in flight; a stop always wins. */
    private fun stoppedElsewhere(): AlbumLookupRun? = store.run()?.takeIf { !it.active }

    private fun save(s: AlbumLookupRun, onProgress: (AlbumLookupRun) -> Unit): AlbumLookupRun {
        val saved = stoppedElsewhere() ?: s.also { store.saveRun(it) }
        onProgress(saved)
        return saved
    }

    companion object {
        const val MAX_FAILURES_IN_A_ROW = 3

        /**
         * Albums to look up, grouped as the Albums tab groups them. By default only albums that miss something: no
         * artwork on any track, no year on any track, or no album-artist tag on any track; [includeAll] takes every
         * album. Albums without a name and albums already in the review list (any status) are left out.
         */
        fun candidates(albums: List<AlbumGroup>, includeAll: Boolean, reviewed: Set<String>): List<AlbumGroup> =
            albums.filter { a ->
                !Placeholders.isUnknownAlbum(a.name) && a.songs.isNotEmpty() && a.key() !in reviewed &&
                    (includeAll || missesSomething(a))
            }

        fun missesSomething(a: AlbumGroup): Boolean =
            a.songs.all { it.artworkPath.isNullOrBlank() } ||
                a.songs.all { (it.year ?: 0) <= 0 } ||
                a.songs.all { Placeholders.isUnknownArtist(it.albumArtist) }

        /** A rough time left in whole minutes (at least 1): about three requests a second-spaced album, plus covers. */
        fun minutesLeft(remaining: Int): Int = ((remaining * SECONDS_PER_ALBUM + 59) / 60).coerceAtLeast(1)

        private const val SECONDS_PER_ALBUM = 4

        /**
         * True when the batch tag write that Apply opened really changed the album: no file failed or was skipped
         * (every library row updated too) and at least one file or the `folder.jpg` was saved. Only then is the row
         * marked applied; a closed preview never reaches this, because the sheet reports only after its confirm.
         */
        fun applied(report: BatchReport, folderSaved: Boolean): Boolean =
            report.entries.all { it.outcome == FileOutcome.Written } && (report.entries.isNotEmpty() || folderSaved)
    }
}

package de.yurtemre.sonora.shared.metadata

import de.yurtemre.sonora.shared.fileops.FolderCoverResult
import de.yurtemre.sonora.shared.library.BatchPlan
import de.yurtemre.sonora.shared.library.BatchReport
import de.yurtemre.sonora.shared.library.BatchTagEdit
import de.yurtemre.sonora.shared.library.BatchTagFields
import de.yurtemre.sonora.shared.library.BatchTarget
import de.yurtemre.sonora.shared.library.FileOutcome
import de.yurtemre.sonora.shared.model.AlbumGroup
import kotlin.coroutines.cancellation.CancellationException

/**
 * What *Apply* writes for one album of the review list: the release's album, album artist and year and the per-song
 * titles when the track list lines up (as the single lookup sheet offers them), and the found cover, if any.
 */
data class AlbumApplyRequest(
    val key: String,
    val albumName: String,
    val fields: BatchTagFields,
    val titles: Map<Long, String>,
    /** The 500 px Cover Art Archive front image, downloaded only after the confirm; null when none was found. */
    val coverImageUrl: String?,
)

/** One album of a combined preview: its [plan] (the same `BatchTagEdit.plan` the batch sheet shows), and what is left out. */
data class AlbumApplyPlan(
    val request: AlbumApplyRequest,
    val plan: BatchPlan,
    /** Songs whose file can't be read, so they are left as they are. */
    val unreadable: Int,
    /** Songs outside MediaStore that need file access before they can be written. */
    val needAccess: Int,
    val embedCover: Boolean,
) {
    val key: String get() = request.key
    val files: Int get() = plan.toWrite.size
}

/** The combined preview of several albums (D-118): nothing is written before its single confirm. */
data class CombinedApplyPlan(val albums: List<AlbumApplyPlan>) {
    val totalFiles: Int get() = albums.sumOf { it.files }
    val needAccess: Int get() = albums.sumOf { it.needAccess }
}

/** How one album of a batch apply ended. [applied] uses the same rule as a single Apply ([BatchAlbumLookup.applied]). */
data class AlbumApplyResult(
    val key: String,
    val albumName: String,
    val report: BatchReport,
    val folderRequested: Boolean,
    val folder: FolderCoverResult?,
    /** The cover download failed or was not a usable image: nothing of this album was written. */
    val coverFailed: Boolean = false,
) {
    val folderSaved: Boolean get() = folder is FolderCoverResult.Saved
    val applied: Boolean get() = !coverFailed && BatchAlbumLookup.applied(report, folderRequested, folderSaved)
    val written: Int get() = report.succeeded
    val failed: Int get() = report.failed
    val skipped: Int get() = report.count(FileOutcome.Skipped)
}

/** The one report after a batch apply; [notStarted] albums were left because the owner cancelled. */
data class CombinedApplyReport(val results: List<AlbumApplyResult>, val notStarted: List<String>) {
    val applied: Int get() = results.count { it.applied }
    val cancelled: Boolean get() = notStarted.isNotEmpty()
}

/**
 * Batch apply of the review list (D-118): which rows can be ticked, the per-album request and plan, and the album by
 * album run with its bookkeeping. Pure: reading files, downloading covers and writing go through the callers' hooks,
 * which use the single write path (`TagFileAccess`, `FileService.saveFolderCover`).
 */
object AlbumBatchApply {
    /** A row can be ticked when it waits for review, its album is unchanged and Apply has something to write. */
    fun eligible(review: AlbumReview, album: AlbumGroup?): Boolean =
        review.status == ReviewStatus.Pending && album != null && review.matches(album) && review.proposal(album)?.canApply == true

    /** *Select all strong matches*: every eligible row whose release the songs' own titles confirm as Strong. */
    fun strongKeys(reviews: List<AlbumReview>, albums: Map<String, AlbumGroup>): Set<String> =
        reviews.filter { r ->
            val album = albums[r.key]
            eligible(r, album) && album != null && r.proposal(album)?.quality == MatchQuality.Strong
        }.mapTo(LinkedHashSet()) { it.key }

    /** What Apply writes for [review] on [album] now, or null when the row is not [eligible]. */
    fun request(review: AlbumReview, album: AlbumGroup): AlbumApplyRequest? {
        if (!eligible(review, album)) return null
        val best = review.best ?: return null
        val match = review.proposal(album)?.match as? TrackMatch.Matched
        return AlbumApplyRequest(
            key = review.key,
            albumName = review.albumName,
            fields = if (match != null) AlbumLookup.fieldsFor(best.toScored().release) else BatchTagFields(),
            titles = match?.titles.orEmpty(),
            coverImageUrl = review.coverImageUrl,
        )
    }

    /**
     * One album's part of the combined preview: [targets] are the songs whose tags were read from the files. Lookup
     * values equal to the files' apart from case and diacritics are kept ([BatchTagEdit.plan] `keepEquivalent`).
     */
    fun plan(request: AlbumApplyRequest, targets: List<BatchTarget>, embedCover: Boolean, unreadable: Int = 0, needAccess: Int = 0): AlbumApplyPlan {
        val embed = embedCover && request.coverImageUrl != null
        val plan = BatchTagEdit.plan(request.fields, targets, withCover = embed, titles = request.titles, keepEquivalent = true)
        return AlbumApplyPlan(request, plan, unreadable, needAccess, embed)
    }

    /**
     * Writes [jobs] album by album with [write] and marks each album applied with [onApplied] only when it fully
     * succeeded. [isCancelled] is checked before every album: a cancel lets the current album finish and leaves the
     * rest unwritten (listed in [CombinedApplyReport.notStarted]). [onProgress] gets the albums done so far.
     */
    suspend fun <J> run(
        jobs: List<J>,
        nameOf: (J) -> String,
        isCancelled: () -> Boolean,
        write: suspend (J) -> AlbumApplyResult,
        onApplied: suspend (String) -> Unit,
        onProgress: (done: Int) -> Unit = {},
    ): CombinedApplyReport {
        val results = ArrayList<AlbumApplyResult>(jobs.size)
        for ((i, job) in jobs.withIndex()) {
            if (isCancelled()) return CombinedApplyReport(results, jobs.drop(i).map(nameOf))
            try {
                val r = write(job)
                results += r
                if (r.applied) onApplied(r.key)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // A failure outside the per-file report (e.g. storage gone): stop here; this album and the rest are
                // reported as not done (the files themselves are journaled, D-118).
                return CombinedApplyReport(results, jobs.drop(results.size).map(nameOf))
            }
            onProgress(results.size)
        }
        return CombinedApplyReport(results, emptyList())
    }
}

package de.yurtemre.sonora.shared.metadata

import de.yurtemre.sonora.shared.fileops.FolderCoverResult
import de.yurtemre.sonora.shared.library.BatchField
import de.yurtemre.sonora.shared.library.BatchReport
import de.yurtemre.sonora.shared.library.BatchTarget
import de.yurtemre.sonora.shared.library.FileOutcome
import de.yurtemre.sonora.shared.library.TagEdit
import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Batch apply of review rows (D-118): who can be ticked, the combined plan, per-album bookkeeping and cancel. */
class AlbumBatchApplyTest {
    private fun song(id: Long, title: String, track: Int, album: String = "A", year: Int? = null) = Song(
        id = id, title = title, artist = "Artist", album = album, durationMs = 1000, filePath = "/m/$album/$id.mp3",
        trackNumber = track, albumArtist = "Artist", year = year,
    )

    private fun album(name: String, vararg songs: Song) = AlbumGroup(name, "Artist", songs.toList())

    private fun review(
        album: AlbumGroup,
        quality: MatchQuality = MatchQuality.Strong,
        status: ReviewStatus = ReviewStatus.Pending,
        year: Int? = 2020,
        trackTitles: List<String> = album.songs.map { it.title },
        cover: String? = null,
    ) = AlbumReview(
        key = album.key(), albumName = album.name, albumArtist = album.artist, songIds = AlbumReview.sortedIds(album),
        status = status,
        choices = listOf(StoredRelease("mbid-${album.name}", album.name, "Artist", year, trackTitles.size, quality = quality)),
        tracks = trackTitles.mapIndexed { i, t -> StoredTrack(1, i + 1, t) },
        coverImageUrl = cover,
    )

    @Test fun eligibilityLeavesOutRowsThatCannotApply() {
        val a = album("A", song(1, "One", 1))
        assertTrue(AlbumBatchApply.eligible(review(a), a)) // year missing → something to write
        assertFalse(AlbumBatchApply.eligible(review(a, status = ReviewStatus.NoMatch), a))
        assertFalse(AlbumBatchApply.eligible(review(a, status = ReviewStatus.Skipped), a))
        assertFalse(AlbumBatchApply.eligible(review(a), null)) // album left the library
        val changed = album("A", song(1, "One", 1), song(2, "Two", 2))
        assertFalse(AlbumBatchApply.eligible(review(a), changed)) // songs changed since the lookup
        assertFalse(AlbumBatchApply.eligible(review(a, trackTitles = listOf("One", "y", "z")), a)) // mismatch, no cover
        assertTrue(AlbumBatchApply.eligible(review(a, trackTitles = listOf("One", "y", "z"), cover = "u"), a)) // cover only
        assertFalse(AlbumBatchApply.eligible(review(a, trackTitles = listOf("Other"), cover = "u"), a)) // another album
        val done = album("A", song(1, "one", 1, year = 2020))
        assertFalse(AlbumBatchApply.eligible(review(done), done)) // already matches
    }

    @Test fun selectAllStrongTakesOnlyEligibleStrongRows() {
        val a = album("A", song(1, "One", 1))
        val b = album("B", song(2, "Two", 1, album = "B"))
        val c = album("C", song(3, "Three", 1, album = "C", year = 2020))
        val reviews = listOf(review(a), review(b, quality = MatchQuality.Good), review(c))
        val keys = AlbumBatchApply.strongKeys(reviews, listOf(a, b, c).associateBy { it.key() })
        assertEquals(setOf(a.key()), keys)
    }

    /** Rows stored before D-135 keep their *Strong* quality; the songs decide again when the row is shown or applied. */
    @Test fun aStoredStrongRowOfAnotherAlbumIsNeverSelectedOrApplied() {
        val a = album("Weezer", song(1, "My Name Is Jonas", 1, album = "Weezer"), song(2, "No One Else", 2, album = "Weezer"))
        val row = review(a, trackTitles = listOf("Don't Let Go", "Photograph"), cover = "u")
        assertEquals(emptySet(), AlbumBatchApply.strongKeys(listOf(row), mapOf(a.key() to a)))
        assertNull(AlbumBatchApply.request(row, a))
    }

    @Test fun selectAllStrongLeavesOutUncheckedTitlesButTheyCanBeTicked() {
        val a = album("A", song(1, "Track 01", 1), song(2, "Track 02", 2))
        val row = review(a, trackTitles = listOf("One", "Two"))
        assertEquals(emptySet(), AlbumBatchApply.strongKeys(listOf(row), mapOf(a.key() to a)))
        assertEquals(mapOf(1L to "One", 2L to "Two"), assertNotNull(AlbumBatchApply.request(row, a)).titles)
    }

    @Test fun combinedPlanBuildsEachAlbumWithTheBatchPlanner() {
        val a = album("A", song(1, "One", 1), song(2, "Two", 2))
        val b = album("B", song(3, "x", 1, album = "B"))
        val ra = assertNotNull(AlbumBatchApply.request(review(a, trackTitles = listOf("one", "Two (Live)")), a))
        val rb = assertNotNull(AlbumBatchApply.request(review(b, trackTitles = listOf("x", "y"), cover = "https://c/b.jpg"), b))
        assertEquals("2020", ra.fields.year)
        assertTrue(rb.fields.isEmpty()) // tracks don't line up: only the cover is offered
        assertTrue(rb.titles.isEmpty())

        val tags = { s: Song -> TagEdit(title = s.title, artist = "Artist", album = s.album, albumArtist = "Artist") }
        val pa = AlbumBatchApply.plan(ra, a.songs.map { BatchTarget(it.id, it.title, tags(it)) }, embedCover = true)
        val pb = AlbumBatchApply.plan(rb, b.songs.map { BatchTarget(it.id, it.title, tags(it)) }, embedCover = true, unreadable = 0, needAccess = 1)
        assertFalse(pa.embedCover) // no cover found for A, so none is embedded
        assertEquals(2, pa.files)
        val one = pa.plan.items.first { it.songId == 1L }
        assertEquals(listOf(BatchField.Year), one.changes.map { it.field }) // "one" vs "One" is not a change
        val two = pa.plan.items.first { it.songId == 2L }
        assertEquals(setOf(BatchField.Title, BatchField.Year), two.changes.map { it.field }.toSet())
        assertTrue(pb.embedCover)
        assertEquals(1, pb.files)
        val combined = CombinedApplyPlan(listOf(pa, pb))
        assertEquals(3, combined.totalFiles)
        assertEquals(1, combined.needAccess)
    }

    @Test fun requestIsNullForIneligibleRows() {
        val a = album("A", song(1, "One", 1, year = 2020))
        assertNull(AlbumBatchApply.request(review(a), a))
    }

    private fun result(key: String, vararg outcomes: FileOutcome, folderRequested: Boolean = false, folder: FolderCoverResult? = null, coverFailed: Boolean = false) =
        AlbumApplyResult(key, key, BatchReport(outcomes.mapIndexed { i, o -> BatchReport.Entry(i.toLong(), "s$i", o) }), folderRequested, folder, coverFailed)

    @Test fun onlyFullySuccessfulAlbumsAreMarkedApplied() = runTest {
        val outcomes = mapOf(
            "ok" to result("ok", FileOutcome.Written, FileOutcome.Written),
            "fail" to result("fail", FileOutcome.Written, FileOutcome.WriteFailed),
            "skip" to result("skip", FileOutcome.Written, FileOutcome.Skipped),
            "folder" to result("folder", FileOutcome.Written, folderRequested = true, folder = FolderCoverResult.Failed),
            "cover" to result("cover", coverFailed = true),
            "folderOnly" to result("folderOnly", folderRequested = true, folder = FolderCoverResult.Saved("/a/folder.jpg")),
        )
        val marked = mutableListOf<String>()
        val progress = mutableListOf<Int>()
        val report = AlbumBatchApply.run(
            outcomes.keys.toList(), nameOf = { it }, isCancelled = { false },
            write = { outcomes.getValue(it) }, onApplied = { marked += it }, onProgress = { progress += it },
        )
        assertEquals(listOf("ok", "folderOnly"), marked)
        assertEquals(2, report.applied)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), progress)
        assertFalse(report.cancelled)
        val fail = report.results.first { it.key == "fail" }
        assertEquals(1, fail.written); assertEquals(1, fail.failed); assertEquals(0, fail.skipped)
        assertEquals(1, report.results.first { it.key == "skip" }.skipped)
    }

    @Test fun cancelFinishesTheCurrentAlbumAndLeavesTheRest() = runTest {
        var cancel = false
        val written = mutableListOf<String>()
        val report = AlbumBatchApply.run(
            listOf("a", "b", "c", "d"), nameOf = { it.uppercase() }, isCancelled = { cancel },
            write = { key ->
                written += key
                if (key == "b") cancel = true // the owner taps Cancel while B is being written
                result(key, FileOutcome.Written)
            },
            onApplied = {},
        )
        assertEquals(listOf("a", "b"), written) // B still finished
        assertEquals(listOf("a", "b"), report.results.map { it.key })
        assertEquals(listOf("C", "D"), report.notStarted)
        assertTrue(report.cancelled)
        assertEquals(2, report.applied)
    }

    @Test fun aThrowingAlbumEndsTheRunWithAPartialReport() = runTest {
        val marked = mutableListOf<String>()
        val report = AlbumBatchApply.run(
            listOf("a", "b", "c"), nameOf = { it.uppercase() }, isCancelled = { false },
            write = { key -> if (key == "b") error("storage gone") else result(key, FileOutcome.Written) },
            onApplied = { marked += it },
        )
        assertEquals(listOf("a"), marked)
        assertEquals(listOf("a"), report.results.map { it.key })
        assertEquals(listOf("B", "C"), report.notStarted)
    }
}

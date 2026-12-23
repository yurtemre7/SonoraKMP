package de.yurtemre.sonora.shared.metadata

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FileAlbumReviewStoreTest {
    private val root: File = Files.createTempDirectory("album-lookup").toFile()
    private val dir = File(root, FileAlbumReviewStore.DIR)
    private val store = FileAlbumReviewStore(dir)

    @AfterTest fun cleanUp() { root.deleteRecursively() }

    private val review = AlbumReview(
        key = "kind of blue|||miles davis",
        albumName = "Kind of Blue",
        albumArtist = "Miles Davis",
        songIds = listOf(1L, 2L),
        status = ReviewStatus.Pending,
        choices = listOf(
            StoredRelease("11111111-1111-1111-1111-111111111111", "Kind of Blue", "Miles Davis", 1959, 2, "US", "CD", 100, 0.97, MatchQuality.Strong, true),
            StoredRelease("22222222-2222-2222-2222-222222222222", "Kind of Blue – Legacy ü", "Miles", null, null, null, null, 40, 0.4, MatchQuality.Weak, null),
        ),
        tracks = listOf(StoredTrack(1, 1, "So What"), StoredTrack(1, 2, "Freddie Freeloader")),
        coverImageUrl = "https://coverartarchive.org/release/x/1-500.jpg",
        covers = listOf(
            CoverImage("1", "https://coverartarchive.org/release/x/1-250.jpg", "https://coverartarchive.org/release/x/1-500.jpg"),
            CoverImage("2", "https://coverartarchive.org/release/x/2-250.jpg", "https://coverartarchive.org/release/x/2-500.jpg"),
        ),
        lookedUpAtMs = 123,
    )

    @Test fun roundTripThroughANewInstance() {
        store.put(review, "thumb".encodeToByteArray())
        store.put(review.copy(key = "b|||c", status = ReviewStatus.NoMatch, tracks = null, coverImageUrl = null))
        val again = FileAlbumReviewStore(dir)
        assertEquals(review, again.get(review.key))
        assertEquals(2, again.all().size)
        assertContentEquals("thumb".encodeToByteArray(), again.thumb(review.key))
        assertNull(again.thumb("b|||c"))
        assertEquals(review.tracklist()!!.tracks.map { it.title }, listOf("So What", "Freddie Freeloader"))
    }

    @Test fun putReplacesAndSetStatusKeepsTheThumb() {
        store.put(review, byteArrayOf(1, 2))
        store.setStatus(review.key, ReviewStatus.Skipped)
        assertEquals(ReviewStatus.Skipped, store.get(review.key)!!.status)
        assertEquals(1, store.all().size)
        assertContentEquals(byteArrayOf(1, 2), store.thumb(review.key))
    }

    @Test fun aChosenCoverSurvivesANewInstance() {
        store.put(review, byteArrayOf(1))
        assertTrue(store.chooseCover(review.key, review.covers[1], byteArrayOf(2)))
        val again = FileAlbumReviewStore(dir)
        assertEquals(review.covers[1].imageUrl, again.get(review.key)!!.coverImageUrl)
        assertEquals(review.covers, again.get(review.key)!!.covers)
        assertContentEquals(byteArrayOf(2), again.thumb(review.key))
    }

    /** Rows stored before D-124 have a cover but no list of covers: they load, keep it, and offer no choice. */
    @Test fun aRowStoredWithoutTheCoverListKeepsItsCover() {
        dir.mkdirs()
        File(dir, "reviews.json").writeText(
            """[{"key":"k","albumName":"A","albumArtist":"B","songIds":[1],"status":"Pending","coverImageUrl":"https://c/1-500.jpg"}]""",
        )
        val old = store.get("k")!!
        assertEquals("https://c/1-500.jpg", old.coverImageUrl)
        assertTrue(old.covers.isEmpty())
        assertFalse(old.hasCoverChoice)
    }

    @Test fun removeDropsTheEntryAndItsThumb() {
        store.put(review, byteArrayOf(1))
        store.remove(review.key)
        assertNull(store.get(review.key))
        assertNull(store.thumb(review.key))
    }

    @Test fun runCursorRoundTrip() {
        assertNull(store.run())
        val run = AlbumLookupRun(listOf("a", "b", "c"), position = 2, found = 1, noMatch = 1)
        store.saveRun(run)
        assertEquals(run, FileAlbumReviewStore(dir).run())
        assertTrue(run.active)
        store.saveRun(run.copy(end = RunEnd.Stopped))
        assertFalse(store.run()!!.active)
        store.saveRun(null)
        assertNull(store.run())
    }

    @Test fun aDamagedFileReadsAsEmptyAndIsKeptAside() {
        dir.mkdirs()
        File(dir, "reviews.json").writeText("{not json")
        File(dir, "run.json").writeText("[]")
        assertTrue(store.all().isEmpty())
        assertNull(store.run())
        store.put(review)
        val aside = dir.listFiles().orEmpty().filter { it.name.startsWith("reviews.json.bad-") }
        assertEquals(1, aside.size)
        assertEquals("{not json", aside.single().readText())
        assertEquals(listOf(review), store.all())
    }

    @Test fun compareAndSaveOnlyWritesTheCurrentActiveRun() {
        val run = AlbumLookupRun(listOf("a", "b"), id = "one")
        assertFalse(store.saveRunIfCurrent(run)) // nothing stored
        store.saveRun(run)
        assertTrue(store.saveRunIfCurrent(run.copy(position = 1)))
        assertEquals(1, store.run()!!.position)
        store.saveRun(AlbumLookupRun(listOf("c"), id = "two"))
        assertFalse(store.saveRunIfCurrent(run.copy(position = 2)))
        assertEquals("two", store.run()!!.id)
        store.saveRun(store.run()!!.copy(end = RunEnd.Stopped))
        assertFalse(store.saveRunIfCurrent(AlbumLookupRun(listOf("c"), id = "two", position = 1)))
        assertEquals(RunEnd.Stopped, store.run()!!.end)
    }

    /** What `AppWiper` relies on: everything lives under the one directory. */
    @Test fun clearRemovesTheWholeDirectory() {
        store.put(review, byteArrayOf(1))
        store.saveRun(AlbumLookupRun(listOf("a")))
        store.clear()
        assertFalse(dir.exists())
        assertTrue(store.all().isEmpty())
        assertNull(store.run())
    }
}

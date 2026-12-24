package de.yurtemre.sonora.shared.metadata

import de.yurtemre.sonora.shared.library.BatchReport
import de.yurtemre.sonora.shared.library.FileOutcome
import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.net.InMemoryResponseCache
import de.yurtemre.sonora.shared.net.OnlineClient
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.net.OnlineGate
import de.yurtemre.sonora.shared.net.allowsOnline
import de.yurtemre.sonora.shared.repo.api.Clock
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InMemoryAlbumReviewStore : AlbumReviewStore {
    val reviews = LinkedHashMap<String, AlbumReview>()
    val thumbs = HashMap<String, ByteArray>()
    var savedRun: AlbumLookupRun? = null
    val runSaves = mutableListOf<AlbumLookupRun>()
    override fun all() = reviews.values.toList()
    override fun get(key: String) = reviews[key]
    override fun put(review: AlbumReview, thumb: ByteArray?) {
        reviews[review.key] = review
        if (thumb != null) thumbs[review.key] = thumb else thumbs.remove(review.key)
    }
    override fun thumb(key: String) = thumbs[key]
    override fun remove(key: String) { reviews.remove(key); thumbs.remove(key) }
    override fun run() = savedRun
    override fun saveRun(run: AlbumLookupRun?) { savedRun = run; run?.let { runSaves += it } }
    override fun saveRunIfCurrent(run: AlbumLookupRun): Boolean {
        val stored = savedRun ?: return false
        if (!stored.active || stored.id != run.id) return false
        saveRun(run)
        return true
    }
    override fun clear() { reviews.clear(); thumbs.clear(); savedRun = null }
}

/** Batch album lookup (D-118): candidates, one album's requests, Weak as No match, gating and the resumable run. */
class BatchAlbumLookupTest {
    private var now = 1_000_000L
    private class Req(val host: String, val path: String, val atMs: Long)
    private val seen = mutableListOf<Req>()
    private var firstAlbumAsked = false

    /** Answers by path, so the order of requests does not matter. */
    private var answers: (String) -> Pair<HttpStatusCode, String> = { path -> answer(path) }
    private val store = InMemoryAlbumReviewStore()

    private fun lookup(online: Boolean = true, metadata: Boolean = true, cover: Boolean = true): BatchAlbumLookup {
        val settings = AppSettings(onlineFeaturesEnabled = online).let {
            it.copy(onlineFeatureFlags = it.onlineFeatureFlags + (OnlineFeature.MetadataLookup to metadata) + (OnlineFeature.CoverArt to cover))
        }
        val engine = MockEngine { req ->
            seen += Req(req.url.host, req.url.encodedPath, now)
            firstAlbumAsked = "album 1" in req.url.parameters["query"].orEmpty()
            val (status, body) = answers(req.url.encodedPath)
            respond(body, status)
        }
        val online = OnlineClient(
            http = HttpClient(engine),
            gate = OnlineGate { settings.allowsOnline(it) },
            clock = Clock { now },
            versionName = "1.0.0+1",
            cache = InMemoryResponseCache(),
            delayFn = { now += it },
        )
        return BatchAlbumLookup(MusicBrainzClient(online), store, Clock { now })
    }

    private val mbid = "11111111-1111-1111-1111-111111111111"

    /** A run as the controller starts it: saved first, so the loop's compare and save accepts it. */
    private fun started(queue: List<String>, id: String = "run-1") = AlbumLookupRun(queue, id = id).also { store.saveRun(it) }

    private fun answer(path: String): Pair<HttpStatusCode, String> = when {
        path == "/ws/2/release" -> HttpStatusCode.OK to """
            {"releases":[{"id":"$mbid","score":100,"title":"Kind of Blue","date":"1959","country":"US","track-count":2,
              "artist-credit":[{"name":"Miles Davis"}],"media":[{"format":"CD","track-count":2}]}]}
        """.trimIndent()
        path == "/ws/2/release/$mbid" -> HttpStatusCode.OK to """
            {"id":"$mbid","title":"Kind of Blue","date":"1959","artist-credit":[{"name":"Miles Davis"}],
             "media":[{"position":1,"format":"CD","tracks":[{"position":1,"title":"So What"},{"position":2,"title":"Freddie Freeloader"}]}]}
        """.trimIndent()
        path == "/release/$mbid" -> HttpStatusCode.OK to """
            {"images":[{"id":"1","front":true,"approved":true,"image":"https://coverartarchive.org/release/$mbid/1.jpg",
              "thumbnails":{"250":"https://coverartarchive.org/release/$mbid/1-250.jpg","500":"https://coverartarchive.org/release/$mbid/1-500.jpg"}}]}
        """.trimIndent()
        path.endsWith("-250.jpg") -> HttpStatusCode.OK to "JPEGTHUMB"
        else -> HttpStatusCode.NotFound to "{}"
    }

    private fun song(id: Long, title: String, album: String, track: Int, art: String? = null, year: Int? = null, albumArtist: String? = "Miles Davis") =
        Song(id = id, title = title, artist = "Miles Davis", album = album, durationMs = 1000, filePath = "/m/$album/$id.flac",
            artworkPath = art, trackNumber = track, year = year, albumArtist = albumArtist)

    private fun kindOfBlue(art: String? = null, year: Int? = null) = AlbumGroup(
        "Kind of Blue", "Miles Davis",
        listOf(song(1, "so what", "Kind of Blue", 1, art, year), song(2, "freddie", "Kind of Blue", 2, art, year)),
    )

    // Candidates

    /** "No AA" has a track artist, so its album artist resolves to it and it misses nothing (M1). */
    @Test fun candidatesAreAlbumsThatMissArtYearOrAlbumArtist() {
        val complete = AlbumGroup("Complete", "A", listOf(song(10, "x", "Complete", 1, art = "/a.jpg", year = 2000)))
        val noArt = AlbumGroup("No art", "A", listOf(song(11, "x", "No art", 1, art = null, year = 2000)))
        val noYear = AlbumGroup("No year", "A", listOf(song(12, "x", "No year", 1, art = "/a.jpg", year = null)))
        val noAlbumArtist = AlbumGroup("No AA", "A", listOf(song(13, "x", "No AA", 1, art = "/a.jpg", year = 2000, albumArtist = " ")))
        val oneHasArt = AlbumGroup(
            "Part art", "A",
            listOf(song(14, "x", "Part art", 1, art = "/a.jpg", year = 2000), song(15, "y", "Part art", 2, art = null, year = 2000)),
        )
        val unknown = AlbumGroup("Unknown Album", "A", listOf(song(16, "x", "", 1)))
        val all = listOf(complete, noArt, noYear, noAlbumArtist, oneHasArt, unknown)

        assertEquals(listOf("No art", "No year"), BatchAlbumLookup.candidates(all, includeAll = false, reviews = emptyList()).map { it.name })
        assertEquals(
            listOf("Complete", "No art", "No year", "No AA", "Part art"),
            BatchAlbumLookup.candidates(all, includeAll = true, reviews = emptyList()).map { it.name },
        )
        assertEquals(listOf("No year"), BatchAlbumLookup.candidates(all, includeAll = false, reviews = listOf(AlbumReview(noArt.key(), "No art", "A", listOf(11L), ReviewStatus.Pending))).map { it.name })
    }

    @Test fun variousArtistsCompilationsStayCandidates() {
        val va = AlbumGroup("Hits", "Various Artists", listOf(song(20, "x", "Hits", 1, albumArtist = "Various Artists")))
        assertEquals(listOf("Hits"), BatchAlbumLookup.candidates(listOf(va), includeAll = false, reviews = emptyList()).map { it.name })
    }

    // One album

    @Test fun strongMatchLoadsTracksAndACoverPreviewForAnAlbumWithoutArt() = runTest {
        val step = assertIs<BatchAlbumLookup.Step.Stored>(lookup().lookUp(kindOfBlue()))
        assertEquals(ReviewStatus.Pending, step.review.status)
        assertEquals(listOf("/ws/2/release", "/ws/2/release/$mbid", "/release/$mbid", "/release/$mbid/1-250.jpg"), seen.map { it.path })
        assertEquals(listOf(1L, 2L), step.review.songIds)
        assertEquals("https://coverartarchive.org/release/$mbid/1-500.jpg", step.review.coverImageUrl)
        assertEquals("JPEGTHUMB", store.thumb(step.review.key)!!.decodeToString())
        val match = assertIs<TrackMatch.Matched>(AlbumLookup.matchTracks(kindOfBlue().localTracks(), step.review.tracklist()!!.tracks))
        assertEquals("So What", match.titles[1L])
        assertEquals(step.review, store.get(kindOfBlue().key()))
    }

    /** A release with [n] front covers in the cover index. */
    private fun answerWithCovers(n: Int) {
        val images = (1..n).joinToString(",") { i ->
            """{"id":"$i","front":true,"approved":true,"image":"https://coverartarchive.org/release/$mbid/$i.jpg",
                "thumbnails":{"250":"https://coverartarchive.org/release/$mbid/$i-250.jpg","500":"https://coverartarchive.org/release/$mbid/$i-500.jpg"}}"""
        }
        answers = { path -> if (path == "/release/$mbid") HttpStatusCode.OK to """{"images":[$images]}""" else answer(path) }
    }

    @Test fun everyFrontCoverIsListedButOnlyTheFirstPreviewIsDownloaded() = runTest {
        answerWithCovers(3)
        val review = assertIs<BatchAlbumLookup.Step.Stored>(lookup().lookUp(kindOfBlue())).review
        assertEquals(listOf("1", "2", "3"), review.covers.map { it.id })
        assertEquals("https://coverartarchive.org/release/$mbid/1-500.jpg", review.coverImageUrl)
        assertTrue(review.hasCoverChoice)
        assertEquals(listOf("/release/$mbid/1-250.jpg"), seen.map { it.path }.filter { it.endsWith(".jpg") })
    }

    @Test fun aSingleFrontCoverIsNoChoice() = runTest {
        val review = assertIs<BatchAlbumLookup.Step.Stored>(lookup().lookUp(kindOfBlue())).review
        assertEquals(1, review.covers.size)
        assertFalse(review.hasCoverChoice)
    }

    @Test fun theChosenCoverAndItsPreviewReplaceTheFirstAndAreWhatApplyWrites() = runTest {
        answerWithCovers(3)
        val album = kindOfBlue()
        val review = assertIs<BatchAlbumLookup.Step.Stored>(lookup().lookUp(album)).review
        assertTrue(store.chooseCover(review.key, review.covers[1], "SECOND".encodeToByteArray()))
        val chosen = store.get(review.key)!!
        assertEquals(review.copy(coverImageUrl = review.covers[1].imageUrl), chosen) // nothing else changes
        assertEquals("SECOND", store.thumb(review.key)!!.decodeToString())
        assertEquals("https://coverartarchive.org/release/$mbid/2-500.jpg", AlbumBatchApply.request(chosen, album)!!.coverImageUrl)
    }

    @Test fun aCoverTheRowDoesNotOfferOrAClosedRowIsLeftAlone() = runTest {
        answerWithCovers(2)
        val review = assertIs<BatchAlbumLookup.Step.Stored>(lookup().lookUp(kindOfBlue())).review
        val new = "NEW".encodeToByteArray()
        assertFalse(store.chooseCover(review.key, CoverImage("9", "https://x/t", "https://x/i"), new))
        assertFalse(store.chooseCover("gone", review.covers[1], new))
        store.setStatus(review.key, ReviewStatus.Skipped)
        assertFalse(store.chooseCover(review.key, review.covers[1], new))
        assertEquals(review.coverImageUrl, store.get(review.key)!!.coverImageUrl)
        assertEquals("JPEGTHUMB", store.thumb(review.key)!!.decodeToString())
    }

    @Test fun requestsKeepTheSharedOneSecondBudget() = runTest {
        lookup().lookUp(kindOfBlue())
        val gaps = seen.zipWithNext { a, b -> b.atMs - a.atMs }
        assertTrue(gaps.all { it >= 1_000 }, "gaps $gaps")
    }

    @Test fun anAlbumWithArtSkipsTheCoverArchive() = runTest {
        lookup().lookUp(kindOfBlue(art = "/art.jpg"))
        assertEquals(listOf("/ws/2/release", "/ws/2/release/$mbid"), seen.map { it.path })
    }

    @Test fun weakBestMatchIsStoredAsNoMatchWithTheRankedList() = runTest {
        answers = { path ->
            if (path == "/ws/2/release") HttpStatusCode.OK to
                """{"releases":[{"id":"$mbid","score":20,"title":"Something else","artist-credit":[{"name":"Nobody"}]}]}"""
            else answer(path)
        }
        val step = assertIs<BatchAlbumLookup.Step.Stored>(lookup().lookUp(kindOfBlue()))
        assertEquals(ReviewStatus.NoMatch, step.review.status)
        assertEquals(MatchQuality.Weak, step.review.best!!.quality)
        assertEquals("Something else", step.review.choices.single().title)
        assertNull(step.review.tracks)
        assertEquals(1, seen.size) // no track list, no cover
    }

    private val otherMbid = "22222222-2222-2222-2222-222222222222"

    /** The search finds [mbid] first, whose songs are another album's, and then [otherMbid] with [otherTitles]. */
    private fun answerWithAWrongFirstRelease(otherTitles: List<String>) {
        fun release(id: String) = """{"id":"$id","score":100,"title":"Kind of Blue","date":"1959","track-count":2,"artist-credit":[{"name":"Miles Davis"}]}"""
        fun tracks(id: String, t: List<String>) = """{"id":"$id","title":"Kind of Blue","artist-credit":[{"name":"Miles Davis"}],
            "media":[{"position":1,"tracks":[${t.mapIndexed { i, n -> """{"position":${i + 1},"title":"$n"}""" }.joinToString(",")}]}]}"""
        answers = { path ->
            when (path) {
                "/ws/2/release" -> HttpStatusCode.OK to """{"releases":[${release(mbid)},${release(otherMbid)}]}"""
                "/ws/2/release/$mbid" -> HttpStatusCode.OK to tracks(mbid, listOf("Milestones", "Sid's Ahead"))
                "/ws/2/release/$otherMbid" -> HttpStatusCode.OK to tracks(otherMbid, otherTitles)
                else -> answer(path)
            }
        }
    }

    @Test fun aReleaseWithOtherSongsIsPassedOverForTheNextOne() = runTest {
        answerWithAWrongFirstRelease(listOf("So What", "Freddie Freeloader"))
        val review = assertIs<BatchAlbumLookup.Step.Stored>(lookup().lookUp(kindOfBlue())).review
        assertEquals(ReviewStatus.Pending, review.status)
        assertEquals(listOf(otherMbid, mbid), review.choices.map { it.mbid })
        assertEquals(listOf(MatchQuality.Strong, MatchQuality.Weak), review.choices.map { it.quality })
        assertEquals("So What", review.tracks!!.first().title)
        assertTrue(seen.none { it.path == "/release/$mbid" }) // no cover of the wrong album either
        assertTrue(seen.any { it.path == "/release/$otherMbid" })
    }

    @Test fun onlyReleasesWithOtherSongsAreNoMatch() = runTest {
        answerWithAWrongFirstRelease(listOf("Blue Train", "Moment's Notice"))
        val review = assertIs<BatchAlbumLookup.Step.Stored>(lookup().lookUp(kindOfBlue())).review
        assertEquals(ReviewStatus.NoMatch, review.status)
        assertEquals(listOf(mbid, otherMbid), review.choices.map { it.mbid }) // kept for Search yourself
        assertTrue(review.choices.all { it.quality == MatchQuality.Weak })
        assertNull(review.tracks)
        assertNull(review.coverImageUrl)
        assertEquals(3, seen.size)
    }

    @Test fun noResultIsStoredAsNoMatch() = runTest {
        answers = { path -> if (path == "/ws/2/release") HttpStatusCode.OK to """{"releases":[]}""" else answer(path) }
        val step = assertIs<BatchAlbumLookup.Step.Stored>(lookup().lookUp(kindOfBlue()))
        assertEquals(ReviewStatus.NoMatch, step.review.status)
        assertTrue(step.review.choices.isEmpty())
    }

    @Test fun aFailedSearchStoresNothing() = runTest {
        answers = { HttpStatusCode.BadRequest to "{}" }
        assertEquals(BatchAlbumLookup.Step.Failed, lookup().lookUp(kindOfBlue()))
        assertTrue(store.reviews.isEmpty())
    }

    // Gating: every combination of the three switches

    @Test fun nothingIsSentWithoutTheGlobalOrMetadataSwitch() = runTest {
        for (online in listOf(true, false)) for (metadata in listOf(true, false)) for (cover in listOf(true, false)) {
            if (online && metadata) continue
            seen.clear()
            store.clear()
            val run = lookup(online, metadata, cover).run(started(listOf(kindOfBlue().key())), mapOf(kindOfBlue().key() to kindOfBlue()))
            assertTrue(seen.isEmpty(), "online=$online metadata=$metadata cover=$cover sent ${seen.map { it.path }}")
            assertEquals(RunEnd.Disabled, run.end)
            assertEquals(0, run.position)
            assertTrue(store.reviews.isEmpty())
        }
    }

    @Test fun withCoverArtOffTheRunStillFindsTagsButSendsNothingToTheCoverArchive() = runTest {
        val step = assertIs<BatchAlbumLookup.Step.Stored>(lookup(cover = false).lookUp(kindOfBlue()))
        assertEquals(ReviewStatus.Pending, step.review.status)
        assertNull(step.review.coverImageUrl)
        assertTrue(step.review.covers.isEmpty())
        assertTrue(seen.all { it.host == "musicbrainz.org" }, seen.map { it.host }.toString())
    }

    // The run

    private fun album(i: Int) = AlbumGroup("Album $i", "Artist", listOf(song(100L + i, "t", "Album $i", 1)))

    @Test fun runLooksUpEveryAlbumAndSavesTheCursorAfterEach() = runTest {
        val albums = (1..3).map(::album)
        val progress = mutableListOf<Int>()
        val end = lookup().run(started(albums.map { it.key() }), albums.associateBy { it.key() }, onProgress = { progress += it.position })
        assertEquals(RunEnd.Finished, end.end)
        assertEquals(3, end.done)
        assertEquals(3, store.reviews.size)
        assertEquals(listOf(1, 2, 3, 3), progress)
        assertEquals(end, store.savedRun)
    }

    @Test fun aKilledRunResumesAtTheNextAlbumNotLookedUp() = runTest {
        val albums = (1..4).map(::album)
        val map = albums.associateBy { it.key() }
        // First process: stopped (killed) after two albums.
        var calls = 0
        lookup().run(started(albums.map { it.key() }), map, shouldStop = { calls++ >= 2 })
        val saved = assertNotNull(store.savedRun)
        assertTrue(saved.active)
        assertEquals(2, saved.position)
        // Album 3 was stored but the cursor was not advanced before the kill.
        store.put(AlbumReview(albums[2].key(), "Album 3", "Artist", listOf(103L), ReviewStatus.NoMatch))
        seen.clear()
        val end = lookup().run(saved, map)
        assertEquals(RunEnd.Finished, end.end)
        assertEquals(1, seen.count { it.path == "/ws/2/release" }) // only album 4
        assertEquals(4, store.reviews.size)
    }

    @Test fun albumsThatLeftTheLibraryAreSkippedWithoutARequest() = runTest {
        val end = lookup().run(started(listOf("gone|||x")), emptyMap())
        assertEquals(RunEnd.Finished, end.end)
        assertTrue(seen.isEmpty())
    }

    @Test fun threeFailuresInARowEndTheRun() = runTest {
        answers = { HttpStatusCode.BadRequest to "{}" }
        val albums = (1..5).map(::album)
        val end = lookup().run(started(albums.map { it.key() }), albums.associateBy { it.key() })
        assertEquals(RunEnd.Failed, end.end)
        assertEquals(3, end.failed)
        assertTrue(store.reviews.isEmpty())
    }

    @Test fun aStopDuringAnAlbumIsNotOverwrittenByTheLoop() = runTest {
        val albums = (1..3).map(::album)
        val start = started(albums.map { it.key() })
        answers = { path ->
            // The owner taps Stop while the first album's search is in flight.
            store.saveRun(start.copy(end = RunEnd.Stopped))
            answer(path)
        }
        val end = lookup().run(start, albums.associateBy { it.key() })
        assertEquals(RunEnd.Stopped, end.end)
        assertEquals(RunEnd.Stopped, store.savedRun!!.end)
        assertEquals(1, seen.count { it.path == "/ws/2/release" })
    }

    @Test fun anEndedRunDoesNothing() = runTest {
        val end = lookup().run(AlbumLookupRun(listOf(album(1).key()), end = RunEnd.Stopped), mapOf(album(1).key() to album(1)))
        assertEquals(RunEnd.Stopped, end.end)
        assertTrue(seen.isEmpty())
    }

    // Review rules

    @Test fun changedAlbumCheck() {
        val review = AlbumReview(kindOfBlue().key(), "Kind of Blue", "Miles Davis", listOf(1L, 2L), ReviewStatus.Pending)
        assertTrue(review.matches(kindOfBlue()))
        assertFalse(review.matches(null))
        assertFalse(review.matches(AlbumGroup("Kind of Blue", "Miles Davis", kindOfBlue().songs.take(1))))
        assertFalse(review.matches(AlbumGroup("Kind of Blue", "Miles Davis", kindOfBlue().songs + song(3, "new", "Kind of Blue", 3))))
    }

    @Test fun appliedOnlyAfterACompleteWrite() {
        fun report(vararg o: FileOutcome) = BatchReport(o.mapIndexed { i, x -> BatchReport.Entry(i.toLong(), "t", x) })
        assertTrue(BatchAlbumLookup.applied(report(FileOutcome.Written, FileOutcome.Written), folderRequested = false, folderSaved = false))
        assertFalse(BatchAlbumLookup.applied(report(FileOutcome.Written, FileOutcome.WriteFailed), folderRequested = false, folderSaved = true))
        assertFalse(BatchAlbumLookup.applied(report(FileOutcome.Written, FileOutcome.Skipped), folderRequested = false, folderSaved = false))
        assertFalse(BatchAlbumLookup.applied(report(FileOutcome.LibraryFailed), folderRequested = false, folderSaved = false))
        assertTrue(BatchAlbumLookup.applied(report(), folderRequested = false, folderSaved = true))
        assertFalse(BatchAlbumLookup.applied(report(), folderRequested = false, folderSaved = false))
    }

    // Review feedback: M1, S1/S2, S4, S5, S6, S8, S12

    @Test fun aMissingAlbumArtistTagAloneDoesNotMakeACandidate() {
        // Art and year present, no ALBUMARTIST tag: the album's artist falls back to the track artist.
        val untagged = AlbumGroup("Tagged", "Miles Davis", listOf(song(30, "x", "Tagged", 1, art = "/a.jpg", year = 1959, albumArtist = null)))
        assertTrue(BatchAlbumLookup.candidates(listOf(untagged), includeAll = false, reviews = emptyList()).isEmpty())
        val unknownArtist = AlbumGroup("Nobody", "Unknown Artist", listOf(song(31, "x", "Nobody", 1, art = "/a.jpg", year = 1959, albumArtist = null)))
        assertEquals(listOf("Nobody"), BatchAlbumLookup.candidates(listOf(unknownArtist), includeAll = false, reviews = emptyList()).map { it.name })
    }

    @Test fun anAlbumRenamedByApplyOrSkippedIsNotACandidateAgain() {
        val renamed = AlbumGroup("Kind of Blue (Remaster)", "Miles Davis", kindOfBlue().songs)
        for (status in listOf(ReviewStatus.Applied, ReviewStatus.Skipped)) {
            val old = AlbumReview(kindOfBlue().key(), "Kind of Blue", "Miles Davis", listOf(1L, 2L), status)
            assertTrue(BatchAlbumLookup.candidates(listOf(renamed), includeAll = true, reviews = listOf(old)).isEmpty(), "$status")
        }
        val pending = AlbumReview(kindOfBlue().key(), "Kind of Blue", "Miles Davis", listOf(1L, 2L), ReviewStatus.Pending)
        assertEquals(1, BatchAlbumLookup.candidates(listOf(renamed), includeAll = true, reviews = listOf(pending)).size)
    }

    @Test fun anOldRunCanNotOverwriteANewerRunOrAStoppedOne() = runTest {
        val albums = (1..3).map(::album)
        val map = albums.associateBy { it.key() }
        val old = started(albums.map { it.key() }, id = "old")
        answers = { path ->
            // Stop, then a new Start, while the old run's first album is in flight.
            store.saveRun(old.copy(end = RunEnd.Stopped))
            store.saveRun(AlbumLookupRun(listOf(albums[2].key()), id = "new"))
            answer(path)
        }
        val end = lookup().run(old, map)
        assertEquals("new", end.id)
        assertEquals(AlbumLookupRun(listOf(albums[2].key()), id = "new"), store.savedRun)
        assertFalse(store.saveRunIfCurrent(old.copy(position = 2)))
        store.saveRun(store.savedRun!!.copy(end = RunEnd.Stopped))
        assertFalse(store.saveRunIfCurrent(AlbumLookupRun(listOf(albums[2].key()), id = "new", position = 1)))
        assertEquals(RunEnd.Stopped, store.savedRun!!.end)
    }

    @Test fun aPausedOrThrottledHostKeepsTheCursorAndTheRunActive() = runTest {
        answers = { HttpStatusCode.ServiceUnavailable to "busy" }
        val albums = (1..3).map(::album)
        val l = lookup()
        val end = l.run(started(albums.map { it.key() }), albums.associateBy { it.key() })
        assertTrue(end.active)
        assertEquals(0, end.position)
        assertEquals(0, end.failed)
        assertTrue(store.reviews.isEmpty())
        // The host is paused now: a retry sends nothing and still keeps the cursor.
        val sent = seen.size
        val again = l.run(end, albums.associateBy { it.key() })
        assertTrue(again.active)
        assertEquals(0, again.position)
        assertEquals(sent, seen.size)
    }

    /** F-12: the server answered one album with an error every time, and no other album was ever looked up. */
    @Test fun anAlbumTheServerKeepsFailingOnDoesNotStopTheOthers() = runTest {
        val albums = (1..3).map(::album)
        val byKey = albums.associateBy { it.key() }
        val search = answers
        val l = lookup()
        var run = started(albums.map { it.key() })
        answers = { path -> if (firstAlbumAsked) HttpStatusCode.InternalServerError to "" else search(path) }
        var jobs = 0
        while (run.active && jobs++ < 30) { now += 5 * 3_600_000L; run = l.run(run, byKey) }
        assertFalse(run.active, "still active after $jobs jobs at ${run.position}")
        assertEquals(RunEnd.Finished, run.end)
        assertEquals(setOf(albums[1].key(), albums[2].key()), store.reviews.keys.toSet())
        assertEquals(1, run.failed)
        assertEquals(3, run.done)
    }

    @Test fun aFailedTrackListOrCoverIndexStoresNothing() = runTest {
        answers = { path -> if (path == "/ws/2/release/$mbid") HttpStatusCode.OK to "<html>" else answer(path) }
        assertEquals(BatchAlbumLookup.Step.Failed, lookup().lookUp(kindOfBlue()))
        assertTrue(store.reviews.isEmpty())
        answers = { path -> if (path == "/release/$mbid") HttpStatusCode.OK to "<html>" else answer(path) }
        assertEquals(BatchAlbumLookup.Step.Failed, lookup().lookUp(kindOfBlue()))
        assertTrue(store.reviews.isEmpty())
        answers = { path -> if (path == "/release/$mbid") HttpStatusCode.ServiceUnavailable to "busy" else answer(path) }
        assertEquals(BatchAlbumLookup.Step.Unavailable, lookup().lookUp(kindOfBlue()))
        assertTrue(store.reviews.isEmpty())
    }

    @Test fun aRequestedFolderJpgMustBeSavedToCountAsApplied() {
        val ok = BatchReport(listOf(BatchReport.Entry(1, "t", FileOutcome.Written)))
        assertFalse(BatchAlbumLookup.applied(ok, folderRequested = true, folderSaved = false))
        assertTrue(BatchAlbumLookup.applied(ok, folderRequested = true, folderSaved = true))
        assertTrue(BatchAlbumLookup.applied(ok, folderRequested = false, folderSaved = false))
    }

    @Test fun anAlbumSavedJustBeforeAKillIsCountedOnResume() = runTest {
        val albums = (1..2).map(::album)
        val run = started(albums.map { it.key() })
        store.put(AlbumReview(albums[0].key(), "Album 1", "Artist", listOf(101L), ReviewStatus.Pending, runId = run.id))
        store.put(AlbumReview(albums[1].key(), "Album 2", "Artist", listOf(102L), ReviewStatus.NoMatch, runId = "other"))
        val end = lookup().run(run, albums.associateBy { it.key() })
        assertEquals(1, end.found)
        assertEquals(0, end.noMatch)
        assertTrue(seen.isEmpty())
    }

    @Test fun minutesLeftRoundsUp() {
        assertEquals(1, BatchAlbumLookup.minutesLeft(0))
        assertEquals(1, BatchAlbumLookup.minutesLeft(15))
        assertEquals(2, BatchAlbumLookup.minutesLeft(16))
    }
}

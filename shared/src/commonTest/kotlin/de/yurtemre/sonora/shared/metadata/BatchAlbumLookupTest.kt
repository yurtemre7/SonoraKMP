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
    override fun clear() { reviews.clear(); thumbs.clear(); savedRun = null }
}

/** Batch album lookup (D-118): candidates, one album's requests, Weak as No match, gating and the resumable run. */
class BatchAlbumLookupTest {
    private var now = 1_000_000L
    private class Req(val host: String, val path: String, val atMs: Long)
    private val seen = mutableListOf<Req>()

    /** Answers by path, so the order of requests does not matter. */
    private var answers: (String) -> Pair<HttpStatusCode, String> = { path -> answer(path) }
    private val store = InMemoryAlbumReviewStore()

    private fun lookup(online: Boolean = true, metadata: Boolean = true, cover: Boolean = true): BatchAlbumLookup {
        val settings = AppSettings(onlineFeaturesEnabled = online).let {
            it.copy(onlineFeatureFlags = it.onlineFeatureFlags + (OnlineFeature.MetadataLookup to metadata) + (OnlineFeature.CoverArt to cover))
        }
        val engine = MockEngine { req ->
            seen += Req(req.url.host, req.url.encodedPath, now)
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

        assertEquals(listOf("No art", "No year", "No AA"), BatchAlbumLookup.candidates(all, includeAll = false, reviewed = emptySet()).map { it.name })
        assertEquals(
            listOf("Complete", "No art", "No year", "No AA", "Part art"),
            BatchAlbumLookup.candidates(all, includeAll = true, reviewed = emptySet()).map { it.name },
        )
        assertEquals(listOf("No year", "No AA"), BatchAlbumLookup.candidates(all, includeAll = false, reviewed = setOf(noArt.key())).map { it.name })
    }

    @Test fun variousArtistsCompilationsStayCandidates() {
        val va = AlbumGroup("Hits", "Various Artists", listOf(song(20, "x", "Hits", 1, albumArtist = "Various Artists")))
        assertEquals(listOf("Hits"), BatchAlbumLookup.candidates(listOf(va), includeAll = false, reviewed = emptySet()).map { it.name })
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
            val run = lookup(online, metadata, cover).run(AlbumLookupRun(listOf(kindOfBlue().key())), mapOf(kindOfBlue().key() to kindOfBlue()))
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
        assertTrue(seen.all { it.host == "musicbrainz.org" }, seen.map { it.host }.toString())
    }

    // The run

    private fun album(i: Int) = AlbumGroup("Album $i", "Artist", listOf(song(100L + i, "t", "Album $i", 1)))

    @Test fun runLooksUpEveryAlbumAndSavesTheCursorAfterEach() = runTest {
        val albums = (1..3).map(::album)
        val progress = mutableListOf<Int>()
        val end = lookup().run(AlbumLookupRun(albums.map { it.key() }), albums.associateBy { it.key() }, onProgress = { progress += it.position })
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
        lookup().run(AlbumLookupRun(albums.map { it.key() }), map, shouldStop = { calls++ >= 2 })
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
        val end = lookup().run(AlbumLookupRun(listOf("gone|||x")), emptyMap())
        assertEquals(RunEnd.Finished, end.end)
        assertTrue(seen.isEmpty())
    }

    @Test fun threeFailuresInARowEndTheRun() = runTest {
        answers = { HttpStatusCode.BadRequest to "{}" }
        val albums = (1..5).map(::album)
        val end = lookup().run(AlbumLookupRun(albums.map { it.key() }), albums.associateBy { it.key() })
        assertEquals(RunEnd.Failed, end.end)
        assertEquals(3, end.failed)
        assertTrue(store.reviews.isEmpty())
    }

    @Test fun aStopDuringAnAlbumIsNotOverwrittenByTheLoop() = runTest {
        val albums = (1..3).map(::album)
        val start = AlbumLookupRun(albums.map { it.key() })
        store.saveRun(start)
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
        assertTrue(BatchAlbumLookup.applied(report(FileOutcome.Written, FileOutcome.Written), folderSaved = false))
        assertFalse(BatchAlbumLookup.applied(report(FileOutcome.Written, FileOutcome.WriteFailed), folderSaved = true))
        assertFalse(BatchAlbumLookup.applied(report(FileOutcome.Written, FileOutcome.Skipped), folderSaved = false))
        assertFalse(BatchAlbumLookup.applied(report(FileOutcome.LibraryFailed), folderSaved = false))
        assertTrue(BatchAlbumLookup.applied(report(), folderSaved = true))
        assertFalse(BatchAlbumLookup.applied(report(), folderSaved = false))
    }

    @Test fun minutesLeftRoundsUp() {
        assertEquals(1, BatchAlbumLookup.minutesLeft(0))
        assertEquals(1, BatchAlbumLookup.minutesLeft(15))
        assertEquals(2, BatchAlbumLookup.minutesLeft(16))
    }
}

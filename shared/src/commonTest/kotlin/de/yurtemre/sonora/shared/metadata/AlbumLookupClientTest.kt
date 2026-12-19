package de.yurtemre.sonora.shared.metadata

import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.net.InMemoryResponseCache
import de.yurtemre.sonora.shared.net.OnlineClient
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.net.OnlineGate
import de.yurtemre.sonora.shared.net.allowsOnline
import de.yurtemre.sonora.shared.repo.api.Clock
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Release search and track list requests of [MusicBrainzClient], through the fake transport. */
class AlbumLookupClientTest {
    private var now = 1_000_000L
    private class Req(val host: String, val path: String, val query: Map<String, String>, val userAgent: String?, val atMs: Long)
    private val seen = mutableListOf<Req>()
    private val answers = ArrayDeque<Pair<HttpStatusCode, String>>()

    private fun client(online: Boolean = true, metadata: Boolean = true): MusicBrainzClient {
        val settings = AppSettings(onlineFeaturesEnabled = online).let {
            it.copy(onlineFeatureFlags = it.onlineFeatureFlags + (OnlineFeature.MetadataLookup to metadata))
        }
        val engine = MockEngine { req ->
            seen += Req(
                req.url.host, req.url.encodedPath,
                req.url.parameters.entries().associate { it.key to it.value.first() },
                req.headers[HttpHeaders.UserAgent], now,
            )
            val (status, body) = answers.removeFirstOrNull() ?: (HttpStatusCode.OK to "{}")
            respond(body, status)
        }
        return MusicBrainzClient(
            OnlineClient(
                http = HttpClient(engine),
                gate = OnlineGate { settings.allowsOnline(it) },
                clock = Clock { now },
                versionName = "1.0.0+1",
                cache = InMemoryResponseCache(),
                delayFn = { now += it },
            ),
        )
    }

    private val releaseSearch = """
        {"created":"2026-12-07T10:00:00.000Z","count":3,"offset":0,"releases":[
          {"id":"11111111-1111-1111-1111-111111111111","score":100,"title":"Kind of Blue","status":"Official",
           "date":"1959-08-17","country":"US","track-count":5,
           "artist-credit":[{"name":"Miles Davis","artist":{"id":"a","name":"Miles Davis"}}],
           "media":[{"format":"CD","track-count":5}],"unknown":{"x":1}},
          {"id":"22222222-2222-2222-2222-222222222222","score":88,"title":"Kind of Blue (Legacy)","date":"2009",
           "artist-credit":[{"name":"Miles","joinphrase":" & ","artist":{"name":"Miles"}},{"name":"Trane"}],
           "media":[{"format":"CD","track-count":3},{"format":"DVD","track-count":4}]},
          {"id":"not-an-mbid","score":50,"title":"Broken"},
          {"id":"33333333-3333-3333-3333-333333333333","score":40,"title":""}
        ]}
    """.trimIndent()

    private val tracklist = """
        {"id":"11111111-1111-1111-1111-111111111111","title":"Kind of Blue","date":"1959-08-17","country":"US",
         "artist-credit":[{"name":"Miles Davis"}],
         "media":[
           {"position":2,"format":"CD","tracks":[{"position":1,"number":"1","title":"Flamenco Sketches"}]},
           {"position":1,"format":"CD","tracks":[
              {"position":2,"number":"2","title":"Freddie Freeloader"},
              {"position":1,"number":"1","title":"","recording":{"title":"So What"}}]}
         ]}
    """.trimIndent()

    @Test fun releaseSearchBuildsQueryAndParses() = runTest {
        answers.addLast(HttpStatusCode.OK to releaseSearch)
        val r = assertIs<MbReleaseSearchResult.Found>(client().searchReleases("Kind of Blue", "Miles Davis"))
        val q = seen.single()
        assertEquals("musicbrainz.org", q.host)
        assertEquals("/ws/2/release", q.path)
        assertEquals("release:\"kind of blue\" AND artist:\"miles davis\"", q.query["query"])
        assertEquals("json", q.query["fmt"])
        assertEquals("10", q.query["limit"])
        assertEquals("SonoraKMP/1.0.0 ( https://github.com/yurtemre7/SonoraKMP )", q.userAgent)
        assertEquals(2, r.releases.size) // bad id and blank title dropped
        val a = r.releases[0]
        assertEquals("Miles Davis", a.artist); assertEquals(1959, a.year); assertEquals(5, a.trackCount)
        assertEquals("US", a.country); assertEquals("CD", a.format); assertEquals(100, a.score)
        val b = r.releases[1]
        assertEquals("Miles & Trane", b.artist); assertEquals(2009, b.year)
        assertEquals(7, b.trackCount) // summed over media
        assertEquals("CD + DVD", b.format); assertNull(b.country)
    }

    @Test fun variousArtistsAndBlankArtistAreLeftOutOfTheQuery() = runTest {
        answers.addLast(HttpStatusCode.OK to releaseSearch)
        answers.addLast(HttpStatusCode.OK to releaseSearch)
        val c = client()
        c.searchReleases("Mix", "Various Artists")
        c.searchReleases("Mix 2", " ")
        assertEquals("release:\"mix\"", seen[0].query["query"])
        assertEquals("release:\"mix 2\"", seen[1].query["query"])
    }

    @Test fun gateOffSendsNothingAndBlankAlbumNeverAsks() = runTest {
        assertEquals(MbReleaseSearchResult.Disabled, client(online = false).searchReleases("A", "B"))
        assertEquals(MbReleaseSearchResult.Disabled, client(metadata = false).searchReleases("A", "B"))
        assertEquals(MbTracklistResult.Disabled, client(metadata = false).loadTracklist("11111111-1111-1111-1111-111111111111"))
        assertEquals(MbReleaseSearchResult.NotFound, client().searchReleases("  ", "B"))
        assertTrue(seen.isEmpty())
    }

    @Test fun emptyNotFoundAndBadJson() = runTest {
        val c = client()
        answers.addLast(HttpStatusCode.OK to """{"releases":[]}""")
        assertEquals(MbReleaseSearchResult.NotFound, c.searchReleases("A", "B"))
        answers.addLast(HttpStatusCode.NotFound to "{}")
        assertEquals(MbReleaseSearchResult.NotFound, c.searchReleases("A2", "B"))
        answers.addLast(HttpStatusCode.OK to "<html>")
        assertEquals(MbReleaseSearchResult.Failed, c.searchReleases("A3", "B"))
    }

    @Test fun releaseSearchIsCachedAndBacksOffOn503() = runTest {
        val c = client()
        answers.addLast(HttpStatusCode.ServiceUnavailable to "busy")
        answers.addLast(HttpStatusCode.OK to releaseSearch)
        assertIs<MbReleaseSearchResult.Found>(c.searchReleases("Kind of Blue", "Miles Davis"))
        assertTrue(seen[1].atMs - seen[0].atMs >= 2_000)
        c.searchReleases("kind of blue ", "Miles Davis")
        assertEquals(2, seen.size)
    }

    @Test fun persistentThrottlingAndAPausedHostAreUnavailableNotFailed() = runTest {
        val c = client()
        repeat(5) { answers.addLast(HttpStatusCode.ServiceUnavailable to "busy") }
        assertEquals(MbReleaseSearchResult.Unavailable, c.searchReleases("A", "B"))
        val sent = seen.size
        // The host is paused now: nothing is sent and the answer stays Unavailable.
        assertEquals(MbReleaseSearchResult.Unavailable, c.searchReleases("A2", "B"))
        assertEquals(MbTracklistResult.Unavailable, c.loadTracklist("11111111-1111-1111-1111-111111111111"))
        assertEquals(sent, seen.size)
    }

    @Test fun tracklistSortsDiscsAndFillsTitles() = runTest {
        answers.addLast(HttpStatusCode.OK to tracklist)
        val r = assertIs<MbTracklistResult.Found>(client().loadTracklist("11111111-1111-1111-1111-111111111111"))
        val q = seen.single()
        assertEquals("/ws/2/release/11111111-1111-1111-1111-111111111111", q.path)
        assertEquals("recordings artist-credits", q.query["inc"])
        assertEquals(
            listOf(MbTrack(1, 1, "So What"), MbTrack(1, 2, "Freddie Freeloader"), MbTrack(2, 1, "Flamenco Sketches")),
            r.tracklist.tracks,
        )
        assertEquals(3, r.tracklist.release.trackCount)
        assertEquals("Miles Davis", r.tracklist.release.artist)
    }

    @Test fun tracklistWithoutTitlesOrWithBadMbidFails() = runTest {
        val c = client()
        assertEquals(MbTracklistResult.NotFound, c.loadTracklist("../x"))
        assertTrue(seen.isEmpty())
        answers.addLast(HttpStatusCode.OK to """{"id":"11111111-1111-1111-1111-111111111111","title":"T","media":[{"tracks":[{"position":1,"title":""}]}]}""")
        assertEquals(MbTracklistResult.Failed, c.loadTracklist("11111111-1111-1111-1111-111111111111"))
    }
}

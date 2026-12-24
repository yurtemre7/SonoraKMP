package de.yurtemre.sonora.shared.metadata

import kotlinx.io.IOException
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
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class MusicBrainzClientTest {
    private var now = 1_000_000L
    private class Req(val host: String, val path: String, val query: Map<String, String>, val userAgent: String?, val atMs: Long)
    private val seen = mutableListOf<Req>()
    private var offline = false
    private val answers = ArrayDeque<Pair<HttpStatusCode, ByteArray>>()
    private var default: Pair<HttpStatusCode, ByteArray> = HttpStatusCode.OK to "{}".toByteArray()

    private fun answer(status: HttpStatusCode, body: String) { answers.addLast(status to body.toByteArray()) }

    private fun client(
        online: Boolean = true,
        metadata: Boolean = true,
        cover: Boolean = true,
    ): MusicBrainzClient {
        val settings = AppSettings(onlineFeaturesEnabled = online).let {
            it.copy(
                onlineFeatureFlags = it.onlineFeatureFlags +
                    (OnlineFeature.MetadataLookup to metadata) + (OnlineFeature.CoverArt to cover),
            )
        }
        val engine = MockEngine { req ->
            seen += Req(
                req.url.host, req.url.encodedPath,
                req.url.parameters.entries().associate { it.key to it.value.first() },
                req.headers[HttpHeaders.UserAgent], now,
            )
            if (offline) throw IOException("no network")
            val (status, body) = answers.removeFirstOrNull() ?: default
            respond(body, status)
        }
        val onlineClient = OnlineClient(
            http = HttpClient(engine),
            gate = OnlineGate { settings.allowsOnline(it) },
            clock = Clock { now },
            versionName = "1.0.0+1",
            cache = InMemoryResponseCache(),
            delayFn = { now += it },
        )
        return MusicBrainzClient(onlineClient)
    }

    private val sample = """
        {"created":"2026-12-05T10:00:00.000Z","count":2,"offset":0,"recordings":[
          {"id":"rec-2","score":90,"title":"Song B","length":201000,
           "artist-credit":[{"name":"Duo A","joinphrase":" & ","artist":{"id":"a1","name":"Duo A"}},{"name":"Duo B","artist":{"id":"a2","name":"Duo B"}}],
           "releases":[{"id":"11111111-1111-1111-1111-111111111111","title":"Reissue","date":"2015-06-01"},
                       {"id":"22222222-2222-2222-2222-222222222222","title":"Original","date":"2007-05",
                        "media":[{"position":2,"track":[{"number":"7","title":"Song B"}]}]}],
           "unknown-field":{"x":1}},
          {"id":"rec-1","score":100,"title":"Song A","length":null,
           "artist-credit":[{"name":"Solo","artist":{"name":"Solo"}}],"releases":[]}
        ]}
    """.trimIndent()

    @Test fun searchSendsQueryAndUserAgentAndParsesCandidates() = runTest {
        answer(HttpStatusCode.OK, sample)
        val r = client().searchRecordings("Song \"B\"", "Duo A", "Original", 200_000)
        val found = assertIs<MbSearchResult.Found>(r)
        val q = seen.single()
        assertEquals("musicbrainz.org", q.host)
        assertEquals("/ws/2/recording", q.path)
        assertEquals("json", q.query["fmt"])
        assertEquals("5", q.query["limit"])
        assertEquals("recording:\"song \\\"b\\\"\" AND artist:\"duo a\" AND release:\"original\"", q.query["query"])
        assertEquals("SonoraKMP/1.0.0 ( https://github.com/yurtemre7/SonoraKMP )", q.userAgent)

        assertEquals(listOf("rec-1", "rec-2"), found.candidates.map { it.recordingMbid }) // by score
        val b = found.candidates[1]
        assertEquals("Song B", b.title)
        assertEquals("Duo A & Duo B", b.artist)
        assertEquals("Original", b.album) // earliest dated release
        assertEquals(2007, b.year)
        assertEquals("22222222-2222-2222-2222-222222222222", b.releaseMbid)
        assertEquals(7, b.track)
        assertEquals(2, b.disc)
        val a = found.candidates[0]
        assertEquals("", a.album)
        assertEquals(null, a.releaseMbid)
    }

    /** F-14: the song is on the album that was asked for; the candidate was filled in from the single. */
    @Test fun theAlbumThatWasSearchedForComesBeforeTheEarliest() = runTest {
        val body = """{"recordings":[{"id":"rec","score":100,"title":"Song","artist-credit":[{"name":"A"}],"releases":[
            {"id":"11111111-1111-1111-1111-111111111111","title":"Song (single)","date":"1999"},
            {"id":"22222222-2222-2222-2222-222222222222","title":"The Album","date":"2001"},
            {"id":"33333333-3333-3333-3333-333333333333","title":"The Album","date":"2000-05"}]}]}"""
        answer(HttpStatusCode.OK, body)
        val asked = assertIs<MbSearchResult.Found>(client().searchRecordings("Song", "A", " the  album", 0)).candidates.single()
        assertEquals("The Album" to 2000, asked.album to asked.year)
        answer(HttpStatusCode.OK, body)
        val any = assertIs<MbSearchResult.Found>(client().searchRecordings("Song", "A", "My Own Name", 0)).candidates.single()
        assertEquals("Song (single)", any.album)
    }

    @Test fun optionalFieldsAreLeftOutOfTheQuery() = runTest {
        answer(HttpStatusCode.OK, sample)
        client().searchRecordings("T", "", " ", 0)
        assertEquals("recording:\"t\"", seen.single().query["query"])
    }

    @Test fun gateOffSendsNothing() = runTest {
        assertEquals(MbSearchResult.Disabled, client(online = false).searchRecordings("T", "A", "B", 1))
        assertEquals(MbSearchResult.Disabled, client(metadata = false).searchRecordings("T", "A", "B", 1))
        assertEquals(CoverArtResult.Disabled, client(cover = false).findCovers("11111111-1111-1111-1111-111111111111"))
        assertEquals(ImageResult.Disabled, client(online = false).fetchImage("https://coverartarchive.org/release/x/1-250.jpg"))
        assertTrue(seen.isEmpty())
    }

    @Test fun emptyAnswerAndNotFoundAreMisses() = runTest {
        answer(HttpStatusCode.OK, """{"recordings":[]}""")
        assertEquals(MbSearchResult.NotFound, client().searchRecordings("T", "A", "B", 1))
        answer(HttpStatusCode.NotFound, "{}")
        assertEquals(MbSearchResult.NotFound, client().searchRecordings("T2", "A", "B", 1))
    }

    @Test fun missesAndHitsAreCached() = runTest {
        val c = client()
        answer(HttpStatusCode.OK, """{"recordings":[]}""")
        c.searchRecordings("T", "A", "B", 1)
        c.searchRecordings("t ", "A", "B", 1)
        assertEquals(1, seen.size)
    }

    @Test fun malformedJsonFails() = runTest {
        answer(HttpStatusCode.OK, "<html>not json</html>")
        assertEquals(MbSearchResult.Failed, client().searchRecordings("T", "A", "B", 1))
    }

    @Test fun serviceUnavailableBacksOffThenSucceeds() = runTest {
        answer(HttpStatusCode.ServiceUnavailable, "busy")
        answer(HttpStatusCode.OK, sample)
        val r = client().searchRecordings("T", "A", "B", 1)
        assertIs<MbSearchResult.Found>(r)
        assertEquals(2, seen.size)
        assertTrue(seen[1].atMs - seen[0].atMs >= 2_000, "backs off at least 2 s after a 503")
    }

    @Test fun persistentServiceUnavailableFails() = runTest {
        default = HttpStatusCode.ServiceUnavailable to "busy".toByteArray()
        assertEquals(MbSearchResult.Failed, client().searchRecordings("T", "A", "B", 1))
    }

    private val coverIndex = """
        {"release":"https://musicbrainz.org/release/22222222-2222-2222-2222-222222222222","images":[
          {"id":"101","front":true,"back":false,"approved":true,"types":["Front"],
           "image":"http://coverartarchive.org/release/22222222-2222-2222-2222-222222222222/101.jpg",
           "thumbnails":{"250":"http://coverartarchive.org/release/22222222-2222-2222-2222-222222222222/101-250.jpg",
                         "500":"http://coverartarchive.org/release/22222222-2222-2222-2222-222222222222/101-500.jpg",
                         "small":"http://x/s","large":"http://x/l"}},
          {"id":"102","front":false,"approved":true,"image":"http://coverartarchive.org/102.jpg","thumbnails":{}},
          {"id":"103","front":true,"approved":false,"image":"http://coverartarchive.org/103.jpg","thumbnails":{}}
        ]}
    """.trimIndent()

    @Test fun coverIndexKeepsApprovedFrontImages() = runTest {
        answer(HttpStatusCode.OK, coverIndex)
        val r = assertIs<CoverArtResult.Found>(client().findCovers("22222222-2222-2222-2222-222222222222"))
        val q = seen.single()
        assertEquals("coverartarchive.org", q.host)
        assertEquals("/release/22222222-2222-2222-2222-222222222222", q.path)
        assertEquals("SonoraKMP/1.0.0 ( https://github.com/yurtemre7/SonoraKMP )", q.userAgent)
        val img = r.images.single()
        assertEquals("101", img.id)
        assertTrue(img.thumbUrl.endsWith("101-250.jpg"))
        assertTrue(img.imageUrl.endsWith("101-500.jpg"))
    }

    @Test fun coverNotFoundIsNegativelyCachedAndBadMbidSendsNothing() = runTest {
        val c = client()
        answer(HttpStatusCode.NotFound, "Not Found")
        val mbid = "33333333-3333-3333-3333-333333333333"
        assertEquals(CoverArtResult.NotFound, c.findCovers(mbid))
        assertEquals(CoverArtResult.NotFound, c.findCovers(mbid))
        assertEquals(1, seen.size)
        assertEquals(CoverArtResult.NotFound, c.findCovers("../../etc"))
        assertEquals(1, seen.size)
    }

    @Test fun coverServiceUnavailableIsUnavailable() = runTest {
        default = HttpStatusCode.ServiceUnavailable to ByteArray(0)
        assertEquals(CoverArtResult.Unavailable, client().findCovers("44444444-4444-4444-4444-444444444444"))
    }

    @Test fun fetchImageReturnsBytesOnlyFromExpectedHosts() = runTest {
        val bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)
        answers.addLast(HttpStatusCode.OK to bytes)
        val c = client()
        val ok = assertIs<ImageResult.Ok>(c.fetchImage("http://coverartarchive.org/release/x/1-250.jpg"))
        assertContentEquals(bytes, ok.bytes)
        assertEquals("/release/x/1-250.jpg", seen.single().path)
        assertEquals(ImageResult.Failed, c.fetchImage("https://evil.example/pic.jpg"))
        assertEquals(1, seen.size)
    }

    @Test fun sharedBudgetKeepsOneRequestPerSecondAcrossBothHosts() = runTest {
        val c = client()
        answer(HttpStatusCode.OK, sample)
        answer(HttpStatusCode.OK, coverIndex)
        answers.addLast(HttpStatusCode.OK to byteArrayOf(1))
        answers.addLast(HttpStatusCode.OK to byteArrayOf(2))
        c.searchRecordings("T", "A", "B", 1)
        c.findCovers("22222222-2222-2222-2222-222222222222")
        c.fetchImage("https://coverartarchive.org/release/x/1-250.jpg")
        c.fetchImage("https://coverartarchive.org/release/x/1-500.jpg")
        assertEquals(4, seen.size)
        seen.zipWithNext().forEach { (a, b) -> assertTrue(b.atMs - a.atMs >= 1_000, "${b.atMs - a.atMs} ms between requests") }
    }

    @Test fun aLookupTheUserAsksForAgainGoesOutAfterAFailureOffline() = runTest {
        val c = client()
        offline = true
        assertEquals(MbSearchResult.Failed, c.searchRecordings("Song", "", "", 0))
        assertEquals(CoverArtResult.Unavailable, c.findCovers("22222222-2222-2222-2222-222222222222"))
        offline = false
        default = HttpStatusCode.OK to sample.toByteArray()
        assertEquals(MbSearchResult.Failed, c.searchRecordings("Song", "", "", 0), "still paused for work nobody is waiting for")
        c.resume()
        assertTrue(c.searchRecordings("Song", "", "", 0) is MbSearchResult.Found)
    }
}

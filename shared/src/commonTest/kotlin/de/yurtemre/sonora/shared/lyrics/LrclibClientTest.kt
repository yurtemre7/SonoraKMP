package de.yurtemre.sonora.shared.lyrics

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
import kotlin.test.assertTrue

class LrclibClientTest {
    private var now = 1_000_000L
    private class Req(val path: String, val query: Map<String, String>, val userAgent: String?)
    private val seen = mutableListOf<Req>()
    private var getAnswer: Pair<HttpStatusCode, String> = HttpStatusCode.NotFound to "{}"
    private var searchAnswer: Pair<HttpStatusCode, String> = HttpStatusCode.NotFound to "[]"

    private fun client(enabled: Boolean = true): LrclibClient {
        val settings = AppSettings(onlineFeaturesEnabled = enabled)
            .let { it.copy(onlineFeatureFlags = it.onlineFeatureFlags + (OnlineFeature.Lyrics to true)) }
        val engine = MockEngine { req ->
            seen += Req(
                req.url.encodedPath,
                req.url.parameters.entries().associate { it.key to it.value.first() },
                req.headers[HttpHeaders.UserAgent],
            )
            val (status, body) = if (req.url.encodedPath == "/api/get") getAnswer else searchAnswer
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
        return LrclibClient(online)
    }

    private val lrc = "[00:01.00]Hello\n[00:02.00]World"
    private fun track(synced: String?, plain: String? = null, duration: Int = 200, instrumental: Boolean = false, title: String? = null, artist: String? = null) =
        buildString {
            append("""{"duration":$duration,"instrumental":$instrumental""")
            if (synced != null) append(""","syncedLyrics":"${synced.replace("\n", "\\n")}"""")
            if (plain != null) append(""","plainLyrics":"${plain.replace("\n", "\\n")}"""")
            if (title != null) append(""","trackName":"$title"""")
            if (artist != null) append(""","artistName":"$artist"""")
            append("}")
        }

    @Test fun exactMatchSendsSignatureAndUserAgent() = runTest {
        getAnswer = HttpStatusCode.OK to track(lrc)
        val r = client().find("Title & More", "Artist", "Album", 200)
        assertEquals(LrclibResult.Found(lrc, synced = true), r)
        val q = seen.single()
        assertEquals("/api/get", q.path)
        assertEquals(mapOf("track_name" to "Title & More", "artist_name" to "Artist", "album_name" to "Album", "duration" to "200"), q.query)
        assertEquals("SonoraKMP/1.0.0 ( https://github.com/yurtemre7/SonoraKMP )", q.userAgent)
    }

    @Test fun gateOffSendsNothing() = runTest {
        val r = client(enabled = false).find("T", "A", "B", 100)
        assertEquals(LrclibResult.Disabled, r)
        assertTrue(seen.isEmpty())
    }

    @Test fun notFoundFallsBackToSearchThenNotFound() = runTest {
        val r = client().find("T", "A", "", 100)
        assertEquals(LrclibResult.NotFound, r)
        assertEquals(listOf("/api/get", "/api/search"), seen.map { it.path })
        assertTrue("album_name" !in seen[0].query)
        assertTrue("duration" !in seen[1].query)
    }

    @Test fun searchAcceptsOnlyMatchingDuration() = runTest {
        getAnswer = HttpStatusCode.NotFound to "{}"
        searchAnswer = HttpStatusCode.OK to "[" + track(lrc, duration = 260) + "," + track("[00:05.00]Near", duration = 201) + "]"
        val r = client().find("T", "A", "B", 200)
        assertEquals(LrclibResult.Found("[00:05.00]Near", synced = true), r)
    }

    @Test fun plainLyricsAndInstrumentalAndServerError() = runTest {
        getAnswer = HttpStatusCode.OK to track(null, plain = "just words")
        assertEquals(LrclibResult.Found("just words", synced = false), client().find("T", "A", "B", 100))
        getAnswer = HttpStatusCode.OK to track(null, instrumental = true)
        assertEquals(LrclibResult.NotFound, client().find("T2", "A", "B", 100))
        getAnswer = HttpStatusCode.InternalServerError to "oops"
        assertEquals(LrclibResult.Failed, client().find("T3", "A", "B", 100))
    }

    @Test fun throttlingIsUnavailableWithTheTimeLookupsGoOn() = runTest {
        getAnswer = HttpStatusCode.TooManyRequests to ""
        val c = client()
        val first = c.find("T", "A", "B", 100)
        assertEquals(LrclibResult.Unavailable(now + 3_600_000), first)
        // The next lookup says the same without sending anything.
        val n = seen.size
        val until = (c.find("T2", "A", "B", 100) as LrclibResult.Unavailable).untilMs!!
        assertTrue(until > now)
        assertEquals(n, seen.size)
    }

    @Test fun resumeLetsLookupsGoOnAtOnce() = runTest {
        getAnswer = HttpStatusCode.ServiceUnavailable to ""
        val c = client()
        assertTrue(c.find("T", "A", "B", 100) is LrclibResult.Unavailable)
        getAnswer = HttpStatusCode.OK to track(lrc)
        c.resume()
        assertEquals(LrclibResult.Found(lrc, synced = true), c.find("T", "A", "B", 100))
    }

    @Test fun missIsNegativelyCached() = runTest {
        val c = client()
        c.find("T", "A", "B", 100)
        val n = seen.size
        assertEquals(LrclibResult.NotFound, c.find("T", "A", "B", 100))
        assertEquals(n, seen.size)
    }

    @Test fun aBrokenTimeStampFallsBackToThePlainLyrics() = runTest {
        val broken = "[99999999999999999999:00.00] text"
        getAnswer = HttpStatusCode.OK to track(broken, plain = "text")
        assertEquals(LrclibResult.Found("text", synced = false), client().find("T", "A", "B", 100))
        getAnswer = HttpStatusCode.OK to track(broken)
        assertEquals(LrclibResult.NotFound, client().find("T", "A", "B", 100))
    }

    private val monthMs = 31L * 24 * 3_600_000

    /** F-7: lyrics that someone adds later were not found for a year. */
    @Test fun anEmptySearchIsAskedAgainAfterAMonth() = runTest {
        searchAnswer = HttpStatusCode.OK to "[]"
        val c = client()
        assertEquals(LrclibResult.NotFound, c.find("T", "A", "B", 200))
        now += monthMs
        searchAnswer = HttpStatusCode.OK to "[" + track(lrc) + "]"
        assertEquals(LrclibResult.Found(lrc, synced = true), c.find("T", "A", "B", 200))
    }

    /** F-8: a "Greatest Hits" is not the album the lyrics were written down for. */
    @Test fun theSearchDoesNotInsistOnTheAlbum() = runTest {
        client().find("T", "A", "Greatest Hits", 200)
        assertEquals("Greatest Hits", seen[0].query["album_name"])
        assertTrue("album_name" !in seen[1].query)
    }

    @Test fun theSearchTakesPlainLyricsWhenThereAreNoTimedOnes() = runTest {
        val plain = track(null, plain = "just words")
        searchAnswer = HttpStatusCode.OK to "[$plain]"
        assertEquals(LrclibResult.Found("just words", synced = false), client().find("T", "A", "B", 200))
        searchAnswer = HttpStatusCode.OK to "[$plain," + track(lrc) + "]"
        assertEquals(LrclibResult.Found(lrc, synced = true), client().find("T2", "A", "B", 200))
    }

    @Test fun theSearchTakesNoOtherSong() = runTest {
        searchAnswer = HttpStatusCode.OK to "[" + track(lrc, title = "Something Else", artist = "A") + "]"
        assertEquals(LrclibResult.NotFound, client().find("Hello", "A", "B", 200))
        searchAnswer = HttpStatusCode.OK to "[" + track(lrc, title = "Hello! (Remastered 2011)", artist = "Other Name") + "]"
        assertEquals(LrclibResult.Found(lrc, synced = true), client().find("hello", "A", "B", 200))
        // Without a length only the names say which song it is.
        assertEquals(LrclibResult.NotFound, client().find("hello", "Band", "B", 0))
        searchAnswer = HttpStatusCode.OK to "[" + track(lrc, title = "Hello", artist = "a & b") + "]"
        assertEquals(LrclibResult.Found(lrc, synced = true), client().find("Hello", "A", "C", 0))
    }
}

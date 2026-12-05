package de.yurtemre.sonora.shared.scrobble

import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.net.OnlineClient
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.net.OnlineGate
import de.yurtemre.sonora.shared.net.allowsOnline
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.settings.InMemoryQueueBlobStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ListenBrainzScrobblerTest {
    private var now = 1_800_000_000_000L
    private var online = true
    private var featureOn = true
    private val requests = mutableListOf<HttpRequestData>()
    private val bodies = mutableListOf<String>()
    private class Answer(val status: HttpStatusCode, val body: String, val headers: Map<String, String>)
    private val answers = ArrayDeque<Answer>()
    private val accounts = InMemoryListenBrainzAccountStore()
    private val queue = InMemoryQueueBlobStore()

    private fun answer(status: Int, body: String = "{\"status\":\"ok\"}", vararg headers: Pair<String, String>) {
        answers.addLast(Answer(HttpStatusCode.fromValue(status), body, headers.toMap()))
    }

    private fun scrobbler(): ListenBrainzScrobbler {
        val gate = OnlineGate {
            val s = AppSettings(onlineFeaturesEnabled = online)
            s.copy(onlineFeatureFlags = s.onlineFeatureFlags + (OnlineFeature.ListenBrainz to featureOn)).allowsOnline(it)
        }
        val engine = MockEngine { req ->
            requests += req
            bodies += req.body.toByteArray().decodeToString()
            val a = answers.removeFirstOrNull() ?: Answer(HttpStatusCode.OK, "{\"status\":\"ok\"}", emptyMap())
            respond(a.body, a.status, headersOf(*a.headers.map { it.key to listOf(it.value) }.toTypedArray()))
        }
        val client = OnlineClient(
            http = HttpClient(engine), gate = gate, clock = Clock { now }, versionName = "1.0.0+1",
            delayFn = { now += it },
        )
        return ListenBrainzScrobbler(client, gate, accounts, queue, Clock { now })
    }

    private val song = ScrobbleTrack("Artist", "Title", "Album", 200_000)
    private val validBody = """{"code":200,"message":"Token valid.","valid":true,"user_name":"alice"}"""

    @Test fun listenRule() {
        assertFalse(ListenRule.qualifies(30_000, 30_000)) // not longer than 30 s
        assertTrue(ListenRule.qualifies(31_000, 15_500))
        assertFalse(ListenRule.qualifies(200_000, 99_999))
        assertTrue(ListenRule.qualifies(200_000, 100_000))
        // Long songs: 4 minutes is enough.
        assertFalse(ListenRule.qualifies(1_000_000, 239_999))
        assertTrue(ListenRule.qualifies(1_000_000, 240_000))
    }

    @Test fun gateOffSendsNothingAndQueuesNothing() = runTest {
        accounts.save(ListenBrainzAccount("tok", "alice"))
        val s = scrobbler()
        online = false
        assertEquals(ConnectResult.Disabled, s.connect("tok"))
        s.nowPlaying(song)
        assertFalse(s.onTrackEnded(song, now, 200_000))
        assertEquals(FlushResult.Disabled, s.flush())
        featureOn = false; online = true
        assertEquals(ConnectResult.Disabled, s.connect("tok"))
        s.nowPlaying(song)
        assertFalse(s.onTrackEnded(song, now, 200_000))
        assertEquals(FlushResult.Disabled, s.flush())
        assertTrue(requests.isEmpty())
        assertEquals(0, s.status().queued)
    }

    @Test fun connectValidatesAndStoresTheTokenAndUserName() = runTest {
        answer(200, validBody)
        val s = scrobbler()
        assertEquals(ConnectResult.Connected("alice"), s.connect("  abc-123 "))
        val r = requests.single()
        assertEquals(HttpMethod.Get, r.method)
        assertEquals("https://api.listenbrainz.org/1/validate-token", r.url.toString())
        assertEquals("Token abc-123", r.headers[HttpHeaders.Authorization])
        assertTrue(r.headers[HttpHeaders.UserAgent]!!.startsWith("SonoraKMP/1.0.0"))
        assertEquals(ListenBrainzAccount("abc-123", "alice"), accounts.load())
    }

    @Test fun invalidTokenIsNotStored() = runTest {
        answer(200, """{"code":200,"message":"Token invalid.","valid":false}""")
        val s = scrobbler()
        assertEquals(ConnectResult.InvalidToken, s.connect("nope"))
        answer(401, """{"code":401,"error":"Invalid authorization token."}""")
        assertEquals(ConnectResult.InvalidToken, s.connect("nope2"))
        assertNull(accounts.load())
    }

    @Test fun disconnectDeletesTokenAndQueue() = runTest {
        accounts.save(ListenBrainzAccount("tok", "alice"))
        val s = scrobbler()
        assertTrue(s.onTrackEnded(song, now, 150_000))
        assertEquals(1, s.status().queued)
        s.disconnect()
        assertNull(accounts.load())
        assertNull(queue.read())
        assertFalse(s.status().connected)
    }

    @Test fun playingNowPayloadShape() = runTest {
        accounts.save(ListenBrainzAccount("tok", "alice"))
        scrobbler().nowPlaying(song)
        val r = requests.single()
        assertEquals(HttpMethod.Post, r.method)
        assertEquals("https://api.listenbrainz.org/1/submit-listens", r.url.toString())
        assertEquals("Token tok", r.headers[HttpHeaders.Authorization])
        val o = Json.parseToJsonElement(bodies.single()).jsonObject
        assertEquals("playing_now", o["listen_type"]!!.jsonPrimitive.content)
        val listen = o["payload"]!!.jsonArray.single().jsonObject
        assertNull(listen["listened_at"])
        val tm = listen["track_metadata"]!!.jsonObject
        assertEquals("Artist", tm["artist_name"]!!.jsonPrimitive.content)
        assertEquals("Title", tm["track_name"]!!.jsonPrimitive.content)
        assertEquals("Album", tm["release_name"]!!.jsonPrimitive.content)
        val info = tm["additional_info"]!!.jsonObject
        assertEquals("SonoraKMP", info["media_player"]!!.jsonPrimitive.content)
        assertEquals("SonoraKMP", info["submission_client"]!!.jsonPrimitive.content)
        assertEquals(200_000L, info["duration_ms"]!!.jsonPrimitive.content.toLong())
        assertEquals(setOf("media_player", "submission_client", "duration_ms"), info.keys)
        assertEquals(setOf("artist_name", "track_name", "release_name", "additional_info"), tm.keys)
    }

    @Test fun singleListenIsSentAfterThresholdOnly() = runTest {
        accounts.save(ListenBrainzAccount("tok", "alice"))
        val s = scrobbler()
        assertFalse(s.onTrackEnded(song, now, 99_000)) // under half
        assertFalse(s.onTrackEnded(song.copy(durationMs = 20_000), now, 20_000)) // too short
        assertFalse(s.onTrackEnded(ScrobbleTrack.of("", "T", "A", 200_000), now, 200_000)) // unknown artist
        assertTrue(s.onTrackEnded(song.copy(release = null), 1_700_000_123_456L, 150_000))
        assertEquals(FlushResult.Sent(1), s.flush())
        val o = Json.parseToJsonElement(bodies.single()).jsonObject
        assertEquals("single", o["listen_type"]!!.jsonPrimitive.content)
        val listen = o["payload"]!!.jsonArray.single().jsonObject
        assertEquals(1_700_000_123L, listen["listened_at"]!!.jsonPrimitive.content.toLong())
        assertNull(listen["track_metadata"]!!.jsonObject["release_name"])
        assertEquals(0, s.status().queued)
    }

    @Test fun queueIsFlushedInBatchesOf50AsImport() = runTest {
        accounts.save(ListenBrainzAccount("tok", "alice"))
        val s = scrobbler()
        repeat(120) { assertTrue(s.onTrackEnded(song.copy(title = "T$it"), now + it * 1000L, 200_000)) }
        assertEquals(FlushResult.Sent(120), s.flush())
        val sizes = bodies.map { Json.parseToJsonElement(it).jsonObject["payload"]!!.jsonArray.size }
        assertEquals(listOf(50, 50, 20), sizes)
        assertTrue(bodies.all { Json.parseToJsonElement(it).jsonObject["listen_type"]!!.jsonPrimitive.content == "import" })
        // Oldest first.
        val first = Json.parseToJsonElement(bodies[0]).jsonObject["payload"]!!.jsonArray[0].jsonObject
        assertEquals("T0", first["track_metadata"]!!.jsonObject["track_name"]!!.jsonPrimitive.content)
        assertEquals(FlushResult.NothingToSend, s.flush())
    }

    @Test fun unauthorizedMarksReloginAndStopsWithoutRetrying() = runTest {
        accounts.save(ListenBrainzAccount("tok", "alice"))
        val s = scrobbler()
        s.onTrackEnded(song, now, 200_000)
        answer(401, """{"code":401,"error":"Invalid authorization token."}""")
        assertEquals(FlushResult.NeedsRelogin, s.flush())
        assertEquals(1, requests.size)
        assertTrue(accounts.load()!!.needsRelogin)
        assertEquals(1, s.status().queued) // kept for after the re-login
        // No further requests until a new token is pasted.
        assertEquals(FlushResult.NeedsRelogin, s.flush())
        s.nowPlaying(song)
        assertEquals(1, requests.size)
        assertFalse(s.onTrackEnded(song, now, 200_000)) // queued, but no flush is requested
        answer(200, validBody)
        assertEquals(ConnectResult.Connected("alice"), s.connect("new"))
        assertFalse(accounts.load()!!.needsRelogin)
    }

    @Test fun rateLimitedStopsAndReportsResetFromHeaders() = runTest {
        accounts.save(ListenBrainzAccount("tok", "alice"))
        val s = scrobbler()
        s.onTrackEnded(song, now, 200_000)
        // OnlineClient retries 429 itself (honouring Retry-After); after its attempts the flush reports Retry.
        repeat(5) { answer(429, "{}", "Retry-After" to "7", "X-RateLimit-Reset-In" to "7") }
        val r = s.flush()
        assertEquals(FlushResult.Retry(7_000), r)
        assertEquals(1, s.status().queued)
        assertTrue(now >= 1_800_000_000_000L + 4 * 7_000) // waited per Retry-After between attempts
    }

    @Test fun exhaustedBudgetPausesBeforeTheNextBatch() = runTest {
        accounts.save(ListenBrainzAccount("tok", "alice"))
        val s = scrobbler()
        repeat(60) { s.onTrackEnded(song.copy(title = "T$it"), now + it * 1000L, 200_000) }
        answer(200, "{\"status\":\"ok\"}", "X-RateLimit-Remaining" to "0", "X-RateLimit-Reset-In" to "9")
        assertEquals(FlushResult.Retry(9_000), s.flush())
        assertEquals(1, requests.size)
        assertEquals(10, s.status().queued)
    }

    @Test fun serverErrorKeepsQueueAndBadRequestDropsTheBatch() = runTest {
        accounts.save(ListenBrainzAccount("tok", "alice"))
        val s = scrobbler()
        s.onTrackEnded(song, now, 200_000)
        repeat(5) { answer(503, "{}") }
        assertEquals(FlushResult.Retry(null), s.flush())
        assertEquals(1, s.status().queued)

        val s2 = scrobbler()
        // Host is paused after the failed attempts; a fresh scrobbler/client has no pause.
        answer(400, """{"code":400,"error":"bad"}""")
        assertEquals(FlushResult.NothingToSend, s2.flush())
        assertEquals(0, s2.status().queued)
    }
}

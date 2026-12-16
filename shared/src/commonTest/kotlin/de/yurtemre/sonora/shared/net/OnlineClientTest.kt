package de.yurtemre.sonora.shared.net

import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.repo.api.Clock
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OnlineClientTest {
    private var now = 10_000_000L
    private val clock = Clock { now }
    private val delays = mutableListOf<Long>()

    /** One entry per request that reached the engine: (host, clock at start, User-Agent). */
    private class Seen(val host: String, val atMs: Long, val userAgent: String?)
    private val seen = mutableListOf<Seen>()
    private val noHeaders = emptyList<Pair<String, String>>()
    private val statuses = ArrayDeque<Pair<HttpStatusCode, List<Pair<String, String>>>>()

    private fun client(
        settings: AppSettings = AppSettings(onlineFeaturesEnabled = true)
            .let { it.copy(onlineFeatureFlags = it.onlineFeatureFlags + (OnlineFeature.Lyrics to true)) },
        cache: ResponseCache? = null,
        retry: RetryPolicy = RetryPolicy(),
        gate: OnlineGate = OnlineGate { feature -> settings.allowsOnline(feature) },
        onDelay: (Long) -> Unit = {},
    ): OnlineClient {
        val engine = MockEngine { req ->
            seen += Seen(req.url.host, now, req.headers[HttpHeaders.UserAgent])
            val (status, headers) = statuses.removeFirstOrNull() ?: (HttpStatusCode.OK to noHeaders)
            respond("body-${seen.size}", status, headersOf(*headers.map { it.first to listOf(it.second) }.toTypedArray()))
        }
        return OnlineClient(
            http = HttpClient(engine),
            gate = gate,
            clock = clock,
            versionName = "1.2.3+4567",
            cache = cache,
            retry = retry,
            random = Random(42),
            delayFn = { ms -> delays += ms; now += ms; onDelay(ms) },
        )
    }

    @Test fun sendsSharedUserAgentWithoutBuildMetadata() = runTest {
        val c = client()
        c.get(OnlineFeature.Lyrics, "https://lrclib.net/api/get?x=1")
        assertEquals("SonoraKMP/1.2.3 ( https://github.com/yurtemre7/SonoraKMP )", seen.single().userAgent)
        assertEquals(c.userAgent, seen.single().userAgent)
    }

    @Test fun globalSwitchOffRefusesWithoutOpeningASocket() = runTest {
        val c = client(AppSettings(onlineFeaturesEnabled = false).let {
            it.copy(onlineFeatureFlags = it.onlineFeatureFlags + (OnlineFeature.Lyrics to true))
        })
        val e = assertFailsWith<OnlineDisabledException> { c.get(OnlineFeature.Lyrics, "https://lrclib.net/api/get") }
        assertEquals(OnlineFeature.Lyrics, e.feature)
        assertFailsWith<OnlineDisabledException> { c.postJson(OnlineFeature.MetadataLookup, "https://musicbrainz.org/ws/2/x", "{}") }
        assertTrue(seen.isEmpty())
    }

    @Test fun featureSwitchOffRefusesEvenWithGlobalOn() = runTest {
        // Defaults: global on, but Lyrics' own switch is still off.
        val c = client(AppSettings(onlineFeaturesEnabled = true))
        assertFailsWith<OnlineDisabledException> { c.get(OnlineFeature.Lyrics, "https://lrclib.net/api/get") }
        assertTrue(seen.isEmpty())
    }

    @Test fun freshInstallDefaultsAllowOnlyTheUpdateCheck() {
        val d = AppSettings()
        assertFalse(d.onlineFeaturesEnabled)
        assertTrue(d.allowsOnline(OnlineFeature.UpdateCheck))
        OnlineFeature.entries.filter { it != OnlineFeature.UpdateCheck }.forEach { assertFalse(d.allowsOnline(it), it.name) }
    }

    @Test fun gateIsCheckedBeforeTheCache() = runTest {
        val cache = InMemoryResponseCache()
        cache.put("GET https://lrclib.net/api/get", CachedResponse(200, "cached", now + 100_000))
        val c = client(AppSettings(), cache)
        assertFailsWith<OnlineDisabledException> { c.get(OnlineFeature.Lyrics, "https://lrclib.net/api/get", cacheTtlMs = 1000) }
    }

    @Test fun sameHostRequestsAreSpacedByTheMinimumInterval() = runTest {
        val c = client()
        repeat(3) { c.get(OnlineFeature.Lyrics, "https://lyrics.example/api/get?n=$it") }
        assertEquals(3, seen.size)
        assertTrue(seen[1].atMs - seen[0].atMs >= 1_000)
        assertTrue(seen[2].atMs - seen[1].atMs >= 1_000)
    }

    @Test fun lrclibAllowsTenConcurrentRequestsAtATime() = runTest {
        val gate = CompletableDeferred<Unit>()
        val allTenInFlight = CompletableDeferred<Unit>()
        val countLock = Mutex()
        var inFlight = 0
        var maxObserved = 0
        val settings = AppSettings(onlineFeaturesEnabled = true)
            .let { it.copy(onlineFeatureFlags = it.onlineFeatureFlags + (OnlineFeature.Lyrics to true)) }
        val config = MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { req ->
                val cur = countLock.withLock {
                    inFlight++
                    if (inFlight > maxObserved) maxObserved = inFlight
                    inFlight
                }
                if (cur == OnlineClient.LRCLIB_MAX_CONCURRENCY) allTenInFlight.complete(Unit)
                gate.await()
                countLock.withLock { inFlight-- }
                respond("ok-${req.url.encodedQuery}", HttpStatusCode.OK)
            }
        }
        val http = HttpClient(MockEngine(config))
        try {
            val online = OnlineClient(
                http = http,
                gate = OnlineGate { settings.allowsOnline(it) },
                clock = clock,
                versionName = "1.2.3+1",
                delayFn = { ms -> now += ms },
            )
            val jobs = (1..15).map { i ->
                async { online.get(OnlineFeature.Lyrics, "https://lrclib.net/api/get?n=$i") }
            }
            allTenInFlight.await()
            testScheduler.advanceUntilIdle()
            assertEquals(10, countLock.withLock { inFlight })
            assertEquals(10, countLock.withLock { maxObserved })
            gate.complete(Unit)
            jobs.forEach { assertEquals(200, it.await().status) }
            assertEquals(10, countLock.withLock { maxObserved })
        } finally {
            http.close()
        }
    }

    @Test fun musicBrainzAndCoverArtArchiveShareOneBudget() = runTest {
        val c = client(AppSettings(onlineFeaturesEnabled = true).let {
            it.copy(onlineFeatureFlags = it.onlineFeatureFlags + (OnlineFeature.MetadataLookup to true) + (OnlineFeature.CoverArt to true) + (OnlineFeature.Lyrics to true))
        })
        c.get(OnlineFeature.MetadataLookup, "https://musicbrainz.org/ws/2/recording?query=a&fmt=json")
        c.get(OnlineFeature.CoverArt, "https://coverartarchive.org/release/abc/front-500")
        assertTrue(seen[1].atMs - seen[0].atMs >= 1_000)
        // An unrelated host is not delayed by that budget.
        val before = delays.size
        c.get(OnlineFeature.Lyrics, "https://lrclib.net/api/get")
        assertEquals(before, delays.size)
    }

    @Test fun retries503WithExponentialBackoffAndJitter() = runTest {
        statuses += HttpStatusCode.ServiceUnavailable to noHeaders
        statuses += HttpStatusCode.ServiceUnavailable to noHeaders
        statuses += HttpStatusCode.ServiceUnavailable to noHeaders
        val r = client().get(OnlineFeature.Lyrics, "https://lrclib.net/api/get")
        assertEquals(200, r.status)
        assertEquals(4, seen.size)
        // Waits before attempts 2..4: base 2 s, 4 s, 8 s plus up to 25 % jitter.
        assertEquals(3, delays.size)
        listOf(2_000L, 4_000L, 8_000L).forEachIndexed { i, base ->
            assertTrue(delays[i] in base..(base + base / 4), "delay $i = ${delays[i]}")
        }
    }

    @Test fun honoursRetryAfterOn429() = runTest {
        statuses += HttpStatusCode.TooManyRequests to listOf("Retry-After" to "7")
        val r = client().get(OnlineFeature.Lyrics, "https://lrclib.net/api/get")
        assertEquals(200, r.status)
        assertEquals(listOf(7_000L), delays)
        assertEquals(7_000L, seen[1].atMs - seen[0].atMs)
    }

    @Test fun retryAfterBeyondTheCapIsReturnedWithoutWaiting() = runTest {
        statuses += HttpStatusCode.TooManyRequests to listOf("Retry-After" to "86400")
        val r = client().get(OnlineFeature.Lyrics, "https://lrclib.net/api/get")
        assertEquals(429, r.status)
        assertEquals(1, seen.size)
        assertTrue(delays.isEmpty())
    }

    @Test fun givesUpAfterMaxAttemptsThenPausesTheHost() = runTest {
        repeat(10) { statuses += HttpStatusCode.TooManyRequests to noHeaders }
        val c = client(retry = RetryPolicy(maxAttempts = 3))
        val r = c.get(OnlineFeature.Lyrics, "https://lrclib.net/api/get")
        assertEquals(429, r.status)
        assertEquals(3, seen.size)
        assertFailsWith<OnlineHostPausedException> { c.get(OnlineFeature.Lyrics, "https://lrclib.net/api/get?again") }
        assertEquals(3, seen.size)
        now += RetryPolicy().pauseAfterFailureMs + 1
        assertEquals(429, c.get(OnlineFeature.Lyrics, "https://lrclib.net/api/get?later").status) // queue still 429, but it was sent
    }

    @Test fun cacheHitAvoidsTheRequestUntilTheTtlExpires() = runTest {
        val c = client(cache = InMemoryResponseCache())
        val url = "https://lrclib.net/api/get?t=1"
        val first = c.get(OnlineFeature.Lyrics, url, cacheTtlMs = 60_000)
        val second = c.get(OnlineFeature.Lyrics, url, cacheTtlMs = 60_000)
        assertEquals(1, seen.size)
        assertFalse(first.fromCache)
        assertTrue(second.fromCache)
        assertEquals(first.body, second.body)
        now += 60_001
        val third = c.get(OnlineFeature.Lyrics, url, cacheTtlMs = 60_000)
        assertEquals(2, seen.size)
        assertFalse(third.fromCache)
    }

    @Test fun cachesOnlyWhenAskedAndNegativeResultsSeparately() = runTest {
        val c = client(cache = InMemoryResponseCache())
        val plain = "https://lrclib.net/api/get?plain"
        c.get(OnlineFeature.Lyrics, plain)
        c.get(OnlineFeature.Lyrics, plain)
        assertEquals(2, seen.size) // no TTL given: not cached

        statuses += HttpStatusCode.NotFound to noHeaders
        val missing = "https://lrclib.net/api/get?missing"
        assertEquals(404, c.get(OnlineFeature.Lyrics, missing, cacheTtlMs = 1_000, negativeTtlMs = 5_000).status)
        val again = c.get(OnlineFeature.Lyrics, missing, cacheTtlMs = 1_000, negativeTtlMs = 5_000)
        assertEquals(3, seen.size)
        assertEquals(404, again.status)
        assertTrue(again.fromCache)
    }

    @Test fun disablingGateDuringRetryBackoffAbortsWithoutSendingAnotherRequest() = runTest {
        statuses += HttpStatusCode.ServiceUnavailable to noHeaders
        statuses += HttpStatusCode.OK to noHeaders
        var allowed = true
        val c = client(
            gate = OnlineGate { allowed },
            onDelay = { allowed = false },
        )
        val e = assertFailsWith<OnlineDisabledException> {
            c.get(OnlineFeature.Lyrics, "https://lrclib.net/api/get")
        }
        assertEquals(OnlineFeature.Lyrics, e.feature)
        assertEquals(1, seen.size)
        assertEquals(1, delays.size)
    }

    @Test fun userAgentFormat() {
        assertEquals("SonoraKMP/0.9.0-beta.1 ( https://github.com/yurtemre7/SonoraKMP )", OnlineClient.userAgent("0.9.0-beta.1+12"))
    }
}

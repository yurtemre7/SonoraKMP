package de.yurtemre.sonora.shared.net

import de.yurtemre.sonora.shared.repo.api.Clock
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.io.IOException
import kotlin.random.Random

/**
 * Rate and concurrency policy for a host. Hosts with the same [group] share one budget and semaphore
 * (MusicBrainz and the Cover Art Archive share 1 req/s, LRCLIB gets one request at a time, ROADMAP §3.2).
 */
data class HostPolicy(
    val group: String,
    val minIntervalMs: Long,
    val maxConcurrency: Int = 1,
)

data class RetryPolicy(
    /** Total attempts per call, including the first. */
    val maxAttempts: Int = 5,
    val baseDelayMs: Long = 2_000,
    val maxDelayMs: Long = 5 * 60_000,
    /** Jitter adds up to this fraction of the computed delay. */
    val jitterFraction: Double = 0.25,
    /** After a call exhausts its attempts the host is refused for this long. */
    val pauseAfterFailureMs: Long = 60 * 60_000,
)

data class OnlineResponse(
    val status: Int,
    val body: String,
    val headers: Map<String, List<String>>,
    val fromCache: Boolean = false,
    /** Raw body of a [OnlineClient.getBytes] call; [body] is empty then. */
    val bytes: ByteArray? = null,
) {
    val isSuccess: Boolean get() = status in 200..299
}

/**
 * The only way online features reach the network (ROADMAP §3.2). It
 *  - refuses every request, before anything else happens and without opening a socket, unless [gate] allows the
 *    feature (global *Online features* switch and the feature's own switch);
 *  - sends the shared `User-Agent`;
 *  - bounds concurrent requests per host group ([HostPolicy.maxConcurrency]) and keeps [HostPolicy.minIntervalMs]
 *    between their starts;
 *  - retries 429/503 (and I/O errors) with exponential backoff plus jitter, honouring `Retry-After`;
 *  - optionally caches successful responses (and, if asked, 404s) in [cache].
 *
 * [delayFn] and [clock] are injected so tests do not wait; in tests [delayFn] must advance [clock].
 */
class OnlineClient(
    private val http: HttpClient,
    private val gate: OnlineGate,
    private val clock: Clock,
    versionName: String,
    private val cache: ResponseCache? = null,
    private val hostPolicies: Map<String, HostPolicy> = DEFAULT_HOST_POLICIES,
    private val retry: RetryPolicy = RetryPolicy(),
    private val random: Random = Random.Default,
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
) {
    val userAgent: String = userAgent(versionName)

    private class HostState(maxConcurrency: Int) {
        val semaphore = Semaphore(maxConcurrency.coerceAtLeast(1))
        val lock = Mutex()
        var nextAllowedMs = 0L
        private val pauses = HashMap<String, Pause>()

        /** Hosts of a group share the budget, not the pause: one of them being down says nothing about the others. */
        fun pauseOf(host: String) = pauses.getOrPut(host) { Pause() }
    }

    private class Pause {
        var untilMs = 0L

        /** The part of the pause the server asked for (`Retry-After`); [resume] never cuts it short. */
        var serverWaitUntilMs = 0L
    }

    private val states = HashMap<String, HostState>()
    private val statesLock = Mutex()
    private val cacheLock = Mutex()

    /**
     * GET [url]. [cacheTtlMs] (null = do not cache) applies to 2xx answers, [negativeTtlMs] to 404.
     * @throws OnlineDisabledException when a switch is off, [OnlineHostPausedException] while the host is paused.
     */
    suspend fun get(
        feature: OnlineFeature,
        url: String,
        headers: Map<String, String> = emptyMap(),
        cacheTtlMs: Long? = null,
        negativeTtlMs: Long? = null,
    ): OnlineResponse = execute(feature, HttpMethod.Get, url, headers, null, cacheTtlMs, negativeTtlMs)

    /** GET [url] as raw bytes (images). Same gate, User-Agent, limiter and backoff as [get]; never cached. */
    suspend fun getBytes(
        feature: OnlineFeature,
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): OnlineResponse = execute(feature, HttpMethod.Get, url, headers, null, null, null, binary = true)

    /** POST a JSON [body] (never cached). */
    suspend fun postJson(
        feature: OnlineFeature,
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
    ): OnlineResponse = execute(feature, HttpMethod.Post, url, headers, body, null, null)

    /** When requests to [host] go out again, or null when it is not paused. */
    suspend fun pausedUntilMs(host: String): Long? {
        val state = existingState(host) ?: return null
        return state.lock.withLock { state.pauseOf(host).untilMs.takeIf { it > clock.nowMs() } }
    }

    /**
     * Lifts the pause of [host] that repeated failures caused, because the user asked to go on. A wait
     * the server itself asked for with `Retry-After` stays.
     */
    suspend fun resume(host: String) {
        val state = existingState(host) ?: return
        state.lock.withLock { state.pauseOf(host).run { untilMs = minOf(untilMs, serverWaitUntilMs) } }
    }

    private suspend fun existingState(host: String): HostState? =
        statesLock.withLock { states[policyFor(host).group] }

    private fun policyFor(host: String): HostPolicy = hostPolicies[host] ?: HostPolicy(host, DEFAULT_MIN_INTERVAL_MS)

    private suspend fun execute(
        feature: OnlineFeature,
        method: HttpMethod,
        url: String,
        headers: Map<String, String>,
        body: String?,
        cacheTtlMs: Long?,
        negativeTtlMs: Long?,
        binary: Boolean = false,
    ): OnlineResponse {
        // Hard gate: first thing, before cache, limiter or engine.
        if (!gate.isAllowed(feature)) throw OnlineDisabledException(feature)

        val host = Url(url).host.lowercase()
        val cacheKey = if (method == HttpMethod.Get && cache != null && !binary) "GET $url" else null
        if (cacheKey != null) {
            val cached = cacheLock.withLock { cache?.get(cacheKey, clock.nowMs()) }
            if (cached != null) {
                return OnlineResponse(cached.status, cached.body, emptyMap(), fromCache = true)
            }
        }

        val policy = policyFor(host)
        val state = statesLock.withLock { states.getOrPut(policy.group) { HostState(policy.maxConcurrency) } }
        val response = state.semaphore.withPermit {
            state.lock.withLock {
                if (!gate.isAllowed(feature)) throw OnlineDisabledException(feature)
                state.pauseOf(host).untilMs.let { if (clock.nowMs() < it) throw OnlineHostPausedException(host, it) }
            }
            attempt(feature, host, state, policy, method, url, headers, body, binary)
        }

        if (cacheKey != null) {
            val ttl = when {
                response.isSuccess -> cacheTtlMs
                response.status == 404 -> negativeTtlMs
                else -> null
            }
            if (ttl != null && ttl > 0) {
                cacheLock.withLock {
                    cache?.put(cacheKey, CachedResponse(response.status, response.body, clock.nowMs() + ttl))
                }
            }
        }
        return response
    }

    private suspend fun attempt(
        feature: OnlineFeature,
        host: String,
        state: HostState,
        policy: HostPolicy,
        method: HttpMethod,
        url: String,
        headers: Map<String, String>,
        body: String?,
        binary: Boolean,
    ): OnlineResponse {
        var n = 0
        while (true) {
            n++
            val wait = state.lock.withLock {
                if (!gate.isAllowed(feature)) throw OnlineDisabledException(feature)
                state.pauseOf(host).untilMs.let { if (clock.nowMs() < it) throw OnlineHostPausedException(host, it) }
                val scheduledAt = maxOf(clock.nowMs(), state.nextAllowedMs)
                state.nextAllowedMs = scheduledAt + policy.minIntervalMs
                scheduledAt - clock.nowMs()
            }
            if (wait > 0) delayFn(wait)
            // Re-check after waiting for the rate-limit window or retry backoff.
            if (!gate.isAllowed(feature)) throw OnlineDisabledException(feature)
            state.lock.withLock {
                state.pauseOf(host).untilMs.let { if (clock.nowMs() < it) throw OnlineHostPausedException(host, it) }
            }

            var throttled: OnlineResponse? = null
            try {
                val resp = http.request(url) {
                    this.method = method
                    header(HttpHeaders.UserAgent, userAgent)
                    headers.forEach { (k, v) -> header(k, v) }
                    if (body != null) {
                        header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                        setBody(body)
                    }
                }
                val out = OnlineResponse(
                    status = resp.status.value,
                    body = if (binary) "" else resp.bodyAsText(),
                    headers = resp.headers.entries().associate { it.key to it.value },
                    bytes = if (binary) resp.bodyAsBytes() else null,
                )
                if (out.status != 429 && out.status != 503) return out
                throttled = out
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (n >= retry.maxAttempts) {
                    state.lock.withLock { pause(state.pauseOf(host)) }
                    throw e
                }
            }

            val retryAfterMs = throttled?.let { retryAfterMs(it.headers) }
            if (n >= retry.maxAttempts || (retryAfterMs != null && retryAfterMs > retry.maxDelayMs)) {
                state.lock.withLock { pause(state.pauseOf(host), retryAfterMs ?: 0) }
                return throttled ?: error("unreachable: I/O failures rethrow on the last attempt")
            }
            val backoff = retryAfterMs ?: backoffMs(n)
            state.lock.withLock {
                state.nextAllowedMs = maxOf(state.nextAllowedMs, clock.nowMs() + backoff)
            }
        }
    }

    private fun pause(pause: Pause, serverWaitMs: Long = 0) {
        val now = clock.nowMs()
        pause.serverWaitUntilMs = now + serverWaitMs
        pause.untilMs = now + maxOf(retry.pauseAfterFailureMs, serverWaitMs)
    }

    /** 2 s, 4 s, 8 s ... capped at [RetryPolicy.maxDelayMs], plus up to [RetryPolicy.jitterFraction] jitter. */
    private fun backoffMs(attempt: Int): Long {
        val shift = (attempt - 1).coerceIn(0, 30)
        val base = (retry.baseDelayMs shl shift).coerceIn(0, retry.maxDelayMs)
        return base + (base * retry.jitterFraction * random.nextDouble()).toLong()
    }

    /** Numeric `Retry-After` (seconds) only; an HTTP-date falls back to the exponential backoff. */
    private fun retryAfterMs(headers: Map<String, List<String>>): Long? {
        val v = headers.entries.firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }?.value?.firstOrNull()
        return v?.trim()?.toLongOrNull()?.takeIf { it >= 0 }?.times(1000)
    }

    companion object {
        const val PROJECT_URL = "https://github.com/yurtemre7/SonoraKMP"
        const val DEFAULT_MIN_INTERVAL_MS = 1_000L

        /**
         * LRCLIB (lrclib.net/docs) allows an app that names itself about 90 requests a minute per IP, asks for requests
         * one after another and may ban clients that ignore its limit. 750 ms keeps it at 80 a minute.
         */
        const val LRCLIB_MIN_INTERVAL_MS = 750L

        /** `SonoraKMP/<version> ( https://github.com/yurtemre7/SonoraKMP )`; build metadata (`+code`) is dropped. */
        fun userAgent(versionName: String): String = "SonoraKMP/${versionName.substringBefore('+')} ( $PROJECT_URL )"

        private val musicBrainz = HostPolicy("musicbrainz", 1_000)

        /** ROADMAP §3.2: MusicBrainz and the Cover Art Archive share a 1 req/s budget; LRCLIB has its own. */
        val DEFAULT_HOST_POLICIES: Map<String, HostPolicy> = mapOf(
            "musicbrainz.org" to musicBrainz,
            "coverartarchive.org" to musicBrainz,
            "lrclib.net" to HostPolicy("lrclib.net", LRCLIB_MIN_INTERVAL_MS),
        )
    }
}

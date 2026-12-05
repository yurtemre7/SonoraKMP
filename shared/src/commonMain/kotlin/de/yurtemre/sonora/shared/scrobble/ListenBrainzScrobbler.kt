package de.yurtemre.sonora.shared.scrobble

import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.net.OnlineClient
import de.yurtemre.sonora.shared.net.OnlineDisabledException
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.net.OnlineGate
import de.yurtemre.sonora.shared.net.OnlineHostPausedException
import de.yurtemre.sonora.shared.net.OnlineResponse
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.settings.QueueBlobStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.min

/** What the scrobbler needs to know about a song. Tags are the file's raw tags, never a display-filtered title. */
data class ScrobbleTrack(val artist: String, val title: String, val release: String?, val durationMs: Long) {
    /** ListenBrainz requires artist and track name; "Unknown Artist" would only pollute the account. */
    val isSubmittable: Boolean get() = title.isNotBlank() && artist.isNotBlank() && !Placeholders.isUnknownArtist(artist)

    companion object {
        fun of(artist: String, title: String, album: String, durationMs: Long) = ScrobbleTrack(
            artist = artist.trim(), title = title.trim(),
            release = album.takeUnless { Placeholders.isUnknownAlbum(it) }?.trim(),
            durationMs = durationMs,
        )
    }
}

/** A finished listen waiting to be sent. [listenedAtSec] is the unix time the song started playing. */
@Serializable
data class PendingListen(
    val listenedAtSec: Long,
    val artist: String,
    val title: String,
    val release: String? = null,
    val durationMs: Long = 0,
)

/** The linked account. [needsRelogin]: the server refused the token (401); nothing is sent until a new one is pasted. */
data class ListenBrainzAccount(val token: String, val userName: String, val needsRelogin: Boolean = false)

/** Where the user token lives. The Android implementation encrypts it with a Keystore key in app-private storage. */
interface ListenBrainzAccountStore {
    suspend fun load(): ListenBrainzAccount?
    suspend fun save(account: ListenBrainzAccount)
    suspend fun clear()
}

class InMemoryListenBrainzAccountStore : ListenBrainzAccountStore {
    private var account: ListenBrainzAccount? = null
    override suspend fun load() = account
    override suspend fun save(account: ListenBrainzAccount) { this.account = account }
    override suspend fun clear() { account = null }
}

/** The ListenBrainz "is this a listen" rule: the song is longer than 30 s and was played for half of it or 4 minutes. */
object ListenRule {
    const val MIN_TRACK_MS = 30_000L
    const val MAX_REQUIRED_MS = 4 * 60_000L

    fun qualifies(durationMs: Long, playedMs: Long): Boolean =
        durationMs > MIN_TRACK_MS && playedMs >= min(durationMs / 2, MAX_REQUIRED_MS)
}

sealed interface ConnectResult {
    data class Connected(val userName: String) : ConnectResult
    /** The server says the token is not valid. */
    data object InvalidToken : ConnectResult
    /** Online features or the ListenBrainz switch is off; nothing was sent. */
    data object Disabled : ConnectResult
    data object Failed : ConnectResult
}

data class ScrobbleStatus(val userName: String?, val needsRelogin: Boolean, val queued: Int) {
    val connected: Boolean get() = userName != null
}

sealed interface FlushResult {
    data object NothingToSend : FlushResult
    data class Sent(val count: Int) : FlushResult
    /** Stopped early (429, server error, offline); try again after [delayMs] (null = use the caller's backoff). */
    data class Retry(val delayMs: Long? = null) : FlushResult
    data object NeedsRelogin : FlushResult
    data object Disabled : FlushResult
}

/**
 * ListenBrainz scrobbling (ROADMAP §3.1, opt-in). Everything goes through [OnlineClient] with
 * [OnlineFeature.ListenBrainz]: with a switch off no request is made and nothing is queued. Sends `playing_now` and
 * finished listens (`single`, or `import` for a queued batch of up to [BATCH_SIZE]); the queue is one app-private
 * file ([queueStore]) that survives restarts and offline periods. No MusicBrainz ids are sent.
 */
class ListenBrainzScrobbler(
    private val online: OnlineClient,
    private val gate: OnlineGate,
    private val accounts: ListenBrainzAccountStore,
    private val queueStore: QueueBlobStore,
    private val clock: Clock,
    private val baseUrl: String = "https://api.listenbrainz.org",
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val lock = Mutex()

    /** Paste-and-validate: `GET /1/validate-token`; on success the token and user name are stored. */
    suspend fun connect(rawToken: String): ConnectResult {
        val token = rawToken.trim()
        if (token.isEmpty() || token.any { it.isWhitespace() }) return ConnectResult.InvalidToken
        return try {
            val r = online.get(OnlineFeature.ListenBrainz, "$baseUrl/1/validate-token", authHeader(token))
            when {
                r.status == 401 -> ConnectResult.InvalidToken
                !r.isSuccess -> ConnectResult.Failed
                else -> {
                    val o = json.parseToJsonElement(r.body).jsonObject
                    val user = o["user_name"]?.jsonPrimitive?.contentOrNull
                    if (o["valid"]?.jsonPrimitive?.boolean == true && !user.isNullOrBlank()) {
                        lock.withLock { accounts.save(ListenBrainzAccount(token, user)) }
                        ConnectResult.Connected(user)
                    } else ConnectResult.InvalidToken
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: OnlineDisabledException) {
            ConnectResult.Disabled
        } catch (e: Exception) {
            ConnectResult.Failed
        }
    }

    /** Deletes the token and the queued listens. */
    suspend fun disconnect() = lock.withLock {
        accounts.clear()
        queueStore.delete()
    }

    suspend fun status(): ScrobbleStatus = lock.withLock {
        val a = accounts.load()
        ScrobbleStatus(a?.userName, a?.needsRelogin == true, readQueue().size)
    }

    /** Drops the queued listens but keeps the account. */
    suspend fun clearQueue() = lock.withLock { queueStore.delete() }

    /** Best effort `playing_now`; never queued, never retried. */
    suspend fun nowPlaying(track: ScrobbleTrack) {
        if (!track.isSubmittable || !gate.isAllowed(OnlineFeature.ListenBrainz)) return
        val account = lock.withLock { accounts.load() }?.takeUnless { it.needsRelogin } ?: return
        try {
            val body = payload("playing_now", listOf(listen(track.artist, track.title, track.release, track.durationMs, null)))
            val r = online.postJson(OnlineFeature.ListenBrainz, "$baseUrl/1/submit-listens", body, authHeader(account.token))
            if (r.status == 401) markNeedsRelogin(account.token)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // playing_now is a courtesy; a failure changes nothing.
        }
    }

    /**
     * A track ended. If it counts as a listen ([ListenRule]) and an account is linked, it is added to the queue.
     * Returns true when something was queued and can be sent (the caller schedules a flush).
     */
    suspend fun onTrackEnded(track: ScrobbleTrack, startedAtMs: Long, playedMs: Long): Boolean {
        if (!track.isSubmittable || !ListenRule.qualifies(track.durationMs, playedMs)) return false
        if (!gate.isAllowed(OnlineFeature.ListenBrainz)) return false
        return lock.withLock {
            val account = accounts.load() ?: return@withLock false
            val entry = PendingListen(startedAtMs / 1000, track.artist, track.title, track.release, track.durationMs)
            writeQueue((readQueue() + entry).takeLast(MAX_QUEUED))
            !account.needsRelogin
        }
    }

    /** Sends the queue in batches of [BATCH_SIZE]. Calls are serialized. */
    suspend fun flush(): FlushResult {
        var sent = 0
        while (true) {
            if (!gate.isAllowed(OnlineFeature.ListenBrainz)) return FlushResult.Disabled
            when (val step = lock.withLock { sendNextBatch() }) {
                is Step.Sent -> {
                    sent += step.count
                    if (step.pauseMs != null) return FlushResult.Retry(step.pauseMs)
                }
                Step.Dropped -> Unit
                Step.Empty -> return if (sent > 0) FlushResult.Sent(sent) else FlushResult.NothingToSend
                is Step.Stop -> return step.result
            }
        }
    }

    private sealed interface Step {
        data class Sent(val count: Int, val pauseMs: Long?) : Step
        data object Dropped : Step
        data object Empty : Step
        data class Stop(val result: FlushResult) : Step
    }

    private suspend fun sendNextBatch(): Step {
        val account = accounts.load() ?: return Step.Empty
        if (account.needsRelogin) return Step.Stop(FlushResult.NeedsRelogin)
        val queue = readQueue()
        if (queue.isEmpty()) return Step.Empty
        val batch = queue.take(BATCH_SIZE)
        val body = payload(
            if (batch.size == 1) "single" else "import",
            batch.map { listen(it.artist, it.title, it.release, it.durationMs, it.listenedAtSec) },
        )
        val r: OnlineResponse = try {
            online.postJson(OnlineFeature.ListenBrainz, "$baseUrl/1/submit-listens", body, authHeader(account.token))
        } catch (e: CancellationException) {
            throw e
        } catch (e: OnlineDisabledException) {
            return Step.Stop(FlushResult.Disabled)
        } catch (e: OnlineHostPausedException) {
            return Step.Stop(FlushResult.Retry((e.untilMs - clock.nowMs()).coerceAtLeast(0)))
        } catch (e: IOException) {
            return Step.Stop(FlushResult.Retry())
        }
        return when {
            r.isSuccess -> {
                writeQueue(queue.drop(batch.size))
                // Out of budget: wait for the window to reset instead of provoking a 429.
                val pause = if (header(r, "X-RateLimit-Remaining")?.toLongOrNull() == 0L) resetInMs(r) else null
                Step.Sent(batch.size, pause?.takeIf { queue.size > batch.size })
            }
            r.status == 401 -> {
                accounts.save(account.copy(needsRelogin = true))
                Step.Stop(FlushResult.NeedsRelogin)
            }
            r.status == 429 -> Step.Stop(FlushResult.Retry(resetInMs(r)))
            // The server will never accept this payload: drop it rather than block the queue forever.
            r.status == 400 || r.status == 413 || r.status == 422 -> {
                writeQueue(queue.drop(batch.size)); Step.Dropped
            }
            else -> Step.Stop(FlushResult.Retry())
        }
    }

    private suspend fun markNeedsRelogin(token: String) = lock.withLock {
        accounts.load()?.takeIf { it.token == token }?.let { accounts.save(it.copy(needsRelogin = true)) }
    }

    private fun header(r: OnlineResponse, name: String): String? =
        r.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()?.trim()

    /** `Retry-After` first, then `X-RateLimit-Reset-In` (both seconds). */
    private fun resetInMs(r: OnlineResponse): Long? =
        (header(r, "Retry-After") ?: header(r, "X-RateLimit-Reset-In"))?.toLongOrNull()?.takeIf { it >= 0 }?.times(1000)

    private suspend fun readQueue(): List<PendingListen> {
        val text = queueStore.read() ?: return emptyList()
        return try { json.decodeFromString<List<PendingListen>>(text) } catch (_: Exception) { emptyList() }
    }

    private suspend fun writeQueue(list: List<PendingListen>) {
        if (list.isEmpty()) queueStore.delete() else queueStore.write(json.encodeToString(list))
    }

    private fun authHeader(token: String) = mapOf("Authorization" to "Token $token")

    companion object {
        /** Well below the server's limits; keeps each request small. */
        const val BATCH_SIZE = 50
        const val MAX_QUEUED = 5_000
        const val MEDIA_PLAYER = "SonoraKMP"

        internal fun listen(artist: String, title: String, release: String?, durationMs: Long, listenedAtSec: Long?): JsonObject =
            buildJsonObject {
                if (listenedAtSec != null) put("listened_at", listenedAtSec)
                put("track_metadata", buildJsonObject {
                    put("artist_name", artist)
                    put("track_name", title)
                    if (!release.isNullOrBlank()) put("release_name", release)
                    put("additional_info", buildJsonObject {
                        put("media_player", MEDIA_PLAYER)
                        put("submission_client", MEDIA_PLAYER)
                        if (durationMs > 0) put("duration_ms", durationMs)
                    })
                })
            }

        internal fun payload(type: String, listens: List<JsonElement>): String = buildJsonObject {
            put("listen_type", type)
            put("payload", JsonArray(listens))
        }.toString()
    }
}

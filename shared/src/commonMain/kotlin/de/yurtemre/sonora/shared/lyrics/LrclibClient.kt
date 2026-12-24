package de.yurtemre.sonora.shared.lyrics

import de.yurtemre.sonora.shared.net.OnlineClient
import de.yurtemre.sonora.shared.net.OnlineDisabledException
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.net.OnlineHostPausedException
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.appendPathSegments
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs

sealed interface LrclibResult {
    /** [text] is LRC (synced) or plain lyrics, ready for [LyricsParser]. */
    data class Found(val text: String, val synced: Boolean) : LrclibResult
    /** LRCLIB has no usable lyrics for this song (404, instrumental, no match). */
    data object NotFound : LrclibResult
    /** The Online features switch or the Lyrics switch is off; nothing was sent. */
    data object Disabled : LrclibResult
    /** A wrong or unreadable answer for this song. */
    data object Failed : LrclibResult
    /**
     * LRCLIB is unreachable, throttling or paused after repeated failures: worth trying again later. [untilMs] is when
     * lookups go on by themselves; null when nothing is paused.
     */
    data class Unavailable(val untilMs: Long?) : LrclibResult
}

/**
 * LRCLIB (lrclib.net) lookup, ROADMAP §3.2. Goes through [OnlineClient] only (gate, User-Agent, rate limit, cache).
 * One song per call and only on explicit user action (*Get lyrics*, or a library download the user started). The lyrics are for personal display and are never
 * shared as a whole; the user can save them as a file next to the song (LIB-28).
 */
class LrclibClient(private val online: OnlineClient, private val baseUrl: String = "https://lrclib.net") {
    private val host = Url(baseUrl).host.lowercase()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Serializable
    private data class Track(
        val syncedLyrics: String? = null,
        val plainLyrics: String? = null,
        val instrumental: Boolean = false,
        val duration: Double? = null,
        val trackName: String? = null,
        val artistName: String? = null,
    )

    /** Lifts a pause after failures, because the user asked to go on (never a wait LRCLIB itself asked for). */
    suspend fun resume() = online.resume(host)

    private suspend fun unavailable() = LrclibResult.Unavailable(online.pausedUntilMs(host))

    /** Exact signature lookup first; `/api/search` only when that answers 404. [durationSec] <= 0 means unknown. */
    suspend fun find(title: String, artist: String, album: String, durationSec: Int): LrclibResult = try {
        val get = online.get(
            OnlineFeature.Lyrics, url("api/get", title, artist, album, durationSec),
            cacheTtlMs = HIT_TTL_MS, negativeTtlMs = MISS_TTL_MS,
        )
        when {
            get.isSuccess -> decodeTrack(get.body)?.let(::pick) ?: LrclibResult.Failed
            get.status == 404 -> search(title, artist, durationSec)
            isThrottled(get.status) -> unavailable()
            else -> LrclibResult.Failed
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: OnlineDisabledException) {
        LrclibResult.Disabled
    } catch (e: OnlineHostPausedException) {
        LrclibResult.Unavailable(e.untilMs)
    } catch (e: IOException) {
        unavailable()
    }

    /** [OnlineClient] already retried these and paused the host. */
    private fun isThrottled(status: Int) = status == 429 || status == 503

    /**
     * Without the album: it is what differs between a song on its record and on a compilation. An empty list is a 200,
     * so the answer is kept only as long as a miss.
     */
    private suspend fun search(title: String, artist: String, durationSec: Int): LrclibResult {
        val r = online.get(
            OnlineFeature.Lyrics, url("api/search", title, artist, "", 0),
            cacheTtlMs = MISS_TTL_MS, negativeTtlMs = MISS_TTL_MS,
        )
        if (r.status == 404) return LrclibResult.NotFound
        if (isThrottled(r.status)) return unavailable()
        if (!r.isSuccess) return LrclibResult.Failed
        val tracks = try {
            json.decodeFromString<List<Track>>(r.body)
        } catch (e: IllegalArgumentException) {
            return LrclibResult.Failed
        }
        val found = tracks.filter { it.isSong(title, artist, durationSec) }.map(::pick).filterIsInstance<LrclibResult.Found>()
        return found.firstOrNull { it.synced } ?: found.firstOrNull() ?: LrclibResult.NotFound
    }

    /**
     * A search hit is this song when title and length fit. The artist decides only when the length is unknown: LRCLIB
     * searched for the artist already, and many are written differently there (in another script, for one).
     */
    private fun Track.isSong(title: String, artist: String, durationSec: Int): Boolean {
        if (!alike(trackName, title)) return false
        if (durationSec <= 0) return alike(artistName, artist)
        return duration?.let { abs(it - durationSec) <= DURATION_TOLERANCE_SEC } == true
    }

    /** One contains the other, letters and digits only: "Hello" and "Hello! (Remastered 2011)". Unknown names fit. */
    private fun alike(found: String?, wanted: String): Boolean {
        val a = found.orEmpty().lowercase().filter { it.isLetterOrDigit() }
        val b = wanted.lowercase().filter { it.isLetterOrDigit() }
        return a.isEmpty() || b.isEmpty() || a in b || b in a
    }

    private fun pick(t: Track): LrclibResult {
        if (t.instrumental) return LrclibResult.NotFound
        t.syncedLyrics?.takeIf { it.isNotBlank() && LyricsParser.parse(it)?.isSynchronized == true }
            ?.let { return LrclibResult.Found(it, synced = true) }
        t.plainLyrics?.takeIf { it.isNotBlank() }?.let { return LrclibResult.Found(it, synced = false) }
        return LrclibResult.NotFound
    }

    private fun decodeTrack(body: String): Track? = try {
        json.decodeFromString<Track>(body)
    } catch (e: IllegalArgumentException) { // SerializationException is one
        null
    }

    private fun url(path: String, title: String, artist: String, album: String, durationSec: Int): String =
        URLBuilder(baseUrl).apply {
            appendPathSegments(path.split('/'))
            parameters.append("track_name", title)
            parameters.append("artist_name", artist)
            if (album.isNotBlank()) parameters.append("album_name", album)
            if (durationSec > 0) parameters.append("duration", durationSec.toString())
        }.buildString()

    companion object {
        const val DURATION_TOLERANCE_SEC = 2
        /** Lyrics rarely change: keep hits for a year, misses for 30 days (ROADMAP §3.2). */
        const val HIT_TTL_MS = 365L * 24 * 3_600_000
        const val MISS_TTL_MS = 30L * 24 * 3_600_000
    }
}

package de.yurtemre.sonora.shared.metadata

import de.yurtemre.sonora.shared.net.OnlineClient
import de.yurtemre.sonora.shared.net.OnlineDisabledException
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.net.OnlineHostPausedException
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.appendPathSegments
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs

/** One MusicBrainz recording with the release the editor would take album/year from. */
data class MbCandidate(
    val recordingMbid: String,
    val title: String,
    val artist: String,
    val album: String,
    val year: Int?,
    val releaseMbid: String?,
    val track: Int?,
    val disc: Int?,
    val score: Int,
)

sealed interface MbSearchResult {
    /** Up to [MusicBrainzClient.MAX_CANDIDATES] candidates, best first. */
    data class Found(val candidates: List<MbCandidate>) : MbSearchResult
    data object NotFound : MbSearchResult
    /** The Online features switch or the Metadata lookup switch is off; nothing was sent. */
    data object Disabled : MbSearchResult
    /** Network error, throttling, paused host or malformed answer. */
    data object Failed : MbSearchResult
}

/** One MusicBrainz release from an album search. [trackCount] is over all discs. */
data class MbRelease(
    val mbid: String,
    val title: String,
    val artist: String,
    val year: Int?,
    val trackCount: Int?,
    val country: String?,
    val format: String?,
    /** MusicBrainz's own search score, 0..100. */
    val score: Int,
)

sealed interface MbReleaseSearchResult {
    /** Up to [MusicBrainzClient.RELEASE_SEARCH_LIMIT] releases in MusicBrainz order; rank them with [AlbumLookup.rank]. */
    data class Found(val releases: List<MbRelease>) : MbReleaseSearchResult
    data object NotFound : MbReleaseSearchResult
    data object Disabled : MbReleaseSearchResult
    data object Failed : MbReleaseSearchResult

    /** The host is paused, throttling or unreachable: worth trying again later, not a wrong answer. */
    data object Unavailable : MbReleaseSearchResult
}

/** One track of a release; [disc] and [position] are 1-based. */
data class MbTrack(val disc: Int, val position: Int, val title: String)

data class MbTracklist(val release: MbRelease, val tracks: List<MbTrack>)

sealed interface MbTracklistResult {
    data class Found(val tracklist: MbTracklist) : MbTracklistResult
    data object NotFound : MbTracklistResult
    data object Disabled : MbTracklistResult
    data object Failed : MbTracklistResult

    /** See [MbReleaseSearchResult.Unavailable]. */
    data object Unavailable : MbTracklistResult
}

/** A front image of a release in the Cover Art Archive. [thumbUrl] is ~250 px, [imageUrl] ~500 px. Stored in [AlbumReview.covers]. */
@Serializable
data class CoverImage(val id: String, val thumbUrl: String, val imageUrl: String)

sealed interface CoverArtResult {
    data class Found(val images: List<CoverImage>) : CoverArtResult
    data object NotFound : CoverArtResult
    /** The Online features switch or the Cover art switch is off; nothing was sent. */
    data object Disabled : CoverArtResult
    data object Failed : CoverArtResult

    /** See [MbReleaseSearchResult.Unavailable]. */
    data object Unavailable : CoverArtResult
}

sealed interface ImageResult {
    class Ok(val bytes: ByteArray) : ImageResult
    data object Disabled : ImageResult
    data object Failed : ImageResult
}

/**
 * MusicBrainz recording search and Cover Art Archive front images, ROADMAP §3.1/§3.2. Goes through [OnlineClient]
 * only (gate, User-Agent, shared 1 req/s budget, backoff, cache). One song per call and only on explicit user
 * action; never bulk. Nothing here writes tags: the caller prefills the editor and the user saves.
 */
class MusicBrainzClient(
    private val online: OnlineClient,
    private val baseUrl: String = "https://musicbrainz.org",
    private val coverBaseUrl: String = "https://coverartarchive.org",
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    @Serializable
    private data class RecordingSearch(val recordings: List<Rec> = emptyList())

    @Serializable
    private data class Rec(
        val id: String = "",
        val score: Int = 0,
        val title: String = "",
        val length: Long? = null,
        @SerialName("artist-credit") val artistCredit: List<Credit> = emptyList(),
        val releases: List<Rel> = emptyList(),
    )

    @Serializable
    private data class Credit(val name: String? = null, val joinphrase: String? = null, val artist: CreditArtist? = null)

    @Serializable
    private data class CreditArtist(val name: String? = null)

    @Serializable
    private data class Rel(
        val id: String = "",
        val title: String = "",
        val date: String? = null,
        val media: List<Medium> = emptyList(),
    )

    @Serializable
    private data class Medium(val position: Int? = null, val track: List<Trk> = emptyList())

    @Serializable
    private data class Trk(val number: String? = null)

    @Serializable
    private data class ReleaseSearch(val releases: List<Release> = emptyList())

    @Serializable
    private data class Release(
        val id: String = "",
        val score: Int = 0,
        val title: String = "",
        val date: String? = null,
        val country: String? = null,
        @SerialName("track-count") val trackCount: Int? = null,
        @SerialName("artist-credit") val artistCredit: List<Credit> = emptyList(),
        val media: List<ReleaseMedium> = emptyList(),
    )

    @Serializable
    private data class ReleaseMedium(
        val position: Int? = null,
        val format: String? = null,
        @SerialName("track-count") val trackCount: Int? = null,
        val tracks: List<ReleaseTrack> = emptyList(),
    )

    @Serializable
    private data class ReleaseTrack(
        val position: Int? = null,
        val number: String? = null,
        val title: String = "",
        val recording: ReleaseRecording? = null,
    )

    @Serializable
    private data class ReleaseRecording(val title: String? = null)

    @Serializable
    private data class CoverIndex(val images: List<Img> = emptyList())

    @Serializable
    private data class Img(
        val id: String = "",
        val front: Boolean = false,
        val approved: Boolean = true,
        val image: String = "",
        val thumbnails: Map<String, String> = emptyMap(),
    )

    /** Lifts a pause after failures, because the user asked for a lookup (never a wait a server itself asked for). */
    suspend fun resume() {
        online.resume(Url(baseUrl).host.lowercase())
        online.resume(Url(coverBaseUrl).host.lowercase())
    }

    /**
     * Recording search by title (required), artist and album (optional). [durationMs] <= 0 means unknown; it only
     * orders candidates with the same score, it is not part of the query (lengths differ between releases).
     */
    suspend fun searchRecordings(title: String, artist: String, album: String, durationMs: Long): MbSearchResult = try {
        if (title.isBlank()) {
            MbSearchResult.NotFound
        } else {
            val r = online.get(
                OnlineFeature.MetadataLookup, searchUrl(title, artist, album),
                cacheTtlMs = SEARCH_TTL_MS, negativeTtlMs = MISS_TTL_MS,
            )
            when {
                r.status == 404 -> MbSearchResult.NotFound
                !r.isSuccess -> MbSearchResult.Failed
                else -> {
                    val found = parseRecordings(r.body, album, durationMs)
                    when {
                        found == null -> MbSearchResult.Failed
                        found.isEmpty() -> MbSearchResult.NotFound
                        else -> MbSearchResult.Found(found)
                    }
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: OnlineDisabledException) {
        MbSearchResult.Disabled
    } catch (e: OnlineHostPausedException) {
        MbSearchResult.Failed
    } catch (e: IOException) {
        MbSearchResult.Failed
    }

    /**
     * Release search by album (required) and album artist (optional; blank and "Various Artists" are left out of the
     * query). `GET musicbrainz.org/ws/2/release?query=...&fmt=json&limit=10`. The track count is not part of the query
     * (a library may lack a track); [AlbumLookup.rank] uses it to order the answer. One call, only on explicit action.
     */
    suspend fun searchReleases(album: String, albumArtist: String): MbReleaseSearchResult = try {
        if (album.isBlank()) {
            MbReleaseSearchResult.NotFound
        } else {
            val r = online.get(
                OnlineFeature.MetadataLookup, releaseSearchUrl(album, albumArtist),
                cacheTtlMs = SEARCH_TTL_MS, negativeTtlMs = MISS_TTL_MS,
            )
            when {
                r.status == 404 -> MbReleaseSearchResult.NotFound
                isTransient(r.status) -> MbReleaseSearchResult.Unavailable
                !r.isSuccess -> MbReleaseSearchResult.Failed
                else -> {
                    val found = parseReleases(r.body)
                    when {
                        found == null -> MbReleaseSearchResult.Failed
                        found.isEmpty() -> MbReleaseSearchResult.NotFound
                        else -> MbReleaseSearchResult.Found(found)
                    }
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: OnlineDisabledException) {
        MbReleaseSearchResult.Disabled
    } catch (e: OnlineHostPausedException) {
        MbReleaseSearchResult.Unavailable
    } catch (e: IOException) {
        MbReleaseSearchResult.Unavailable
    }

    /** Track list of one release: `GET musicbrainz.org/ws/2/release/<mbid>?inc=recordings+artist-credits&fmt=json`. */
    suspend fun loadTracklist(releaseMbid: String): MbTracklistResult = try {
        if (!MBID.matches(releaseMbid)) {
            MbTracklistResult.NotFound
        } else {
            val url = URLBuilder(baseUrl).apply {
                appendPathSegments("ws", "2", "release", releaseMbid)
                parameters.append("inc", "recordings artist-credits")
                parameters.append("fmt", "json")
            }.buildString()
            val r = online.get(OnlineFeature.MetadataLookup, url, cacheTtlMs = SEARCH_TTL_MS, negativeTtlMs = MISS_TTL_MS)
            when {
                r.status == 404 -> MbTracklistResult.NotFound
                isTransient(r.status) -> MbTracklistResult.Unavailable
                !r.isSuccess -> MbTracklistResult.Failed
                else -> parseTracklist(r.body)?.let { MbTracklistResult.Found(it) } ?: MbTracklistResult.Failed
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: OnlineDisabledException) {
        MbTracklistResult.Disabled
    } catch (e: OnlineHostPausedException) {
        MbTracklistResult.Unavailable
    } catch (e: IOException) {
        MbTracklistResult.Unavailable
    }

    /** Front images of a release (`GET coverartarchive.org/release/<mbid>`), at most [MAX_COVERS]. */
    suspend fun findCovers(releaseMbid: String): CoverArtResult = try {
        if (!MBID.matches(releaseMbid)) {
            CoverArtResult.NotFound
        } else {
            val url = URLBuilder(coverBaseUrl).apply { appendPathSegments("release", releaseMbid) }.buildString()
            val r = online.get(OnlineFeature.CoverArt, url, cacheTtlMs = COVER_HIT_TTL_MS, negativeTtlMs = COVER_MISS_TTL_MS)
            when {
                r.status == 404 -> CoverArtResult.NotFound
                isTransient(r.status) -> CoverArtResult.Unavailable
                !r.isSuccess -> CoverArtResult.Failed
                else -> {
                    val found = parseCovers(r.body)
                    when {
                        found == null -> CoverArtResult.Failed
                        found.isEmpty() -> CoverArtResult.NotFound
                        else -> CoverArtResult.Found(found)
                    }
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: OnlineDisabledException) {
        CoverArtResult.Disabled
    } catch (e: OnlineHostPausedException) {
        CoverArtResult.Unavailable
    } catch (e: IOException) {
        CoverArtResult.Unavailable
    }

    /** Downloads one image from a [CoverImage] URL (only coverartarchive.org / archive.org hosts are accepted). */
    suspend fun fetchImage(url: String): ImageResult = try {
        val safe = safeImageUrl(url)
        if (safe == null) {
            ImageResult.Failed
        } else {
            val r = online.getBytes(OnlineFeature.CoverArt, safe)
            val bytes = r.bytes
            if (r.isSuccess && bytes != null && bytes.isNotEmpty() && bytes.size <= MAX_IMAGE_BYTES) ImageResult.Ok(bytes)
            else ImageResult.Failed
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: OnlineDisabledException) {
        ImageResult.Disabled
    } catch (e: OnlineHostPausedException) {
        ImageResult.Failed
    } catch (e: IOException) {
        ImageResult.Failed
    }

    /** Throttled (429) or a server error after `OnlineClient`'s retries: try again later. */
    private fun isTransient(status: Int) = status == 429 || status >= 500

    private fun searchUrl(title: String, artist: String, album: String): String {
        val query = buildList {
            add("recording:${lucene(title)}")
            if (artist.isNotBlank()) add("artist:${lucene(artist)}")
            if (album.isNotBlank()) add("release:${lucene(album)}")
        }.joinToString(" AND ")
        return URLBuilder(baseUrl).apply {
            appendPathSegments("ws", "2", "recording")
            parameters.append("query", query)
            parameters.append("fmt", "json")
            parameters.append("limit", MAX_CANDIDATES.toString())
        }.buildString()
    }

    private fun releaseSearchUrl(album: String, albumArtist: String): String {
        val query = buildList {
            add("release:${lucene(album)}")
            if (albumArtist.isNotBlank() && !albumArtist.trim().equals("various artists", ignoreCase = true)) {
                add("artist:${lucene(albumArtist)}")
            }
        }.joinToString(" AND ")
        return URLBuilder(baseUrl).apply {
            appendPathSegments("ws", "2", "release")
            parameters.append("query", query)
            parameters.append("fmt", "json")
            parameters.append("limit", RELEASE_SEARCH_LIMIT.toString())
        }.buildString()
    }

    /** Phrase query; lower-cased and whitespace-collapsed so equal searches share one cache entry. */
    private fun lucene(s: String): String =
        "\"" + s.trim().lowercase().replace(WHITESPACE, " ").replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun parseRecordings(body: String, album: String, durationMs: Long): List<MbCandidate>? {
        val parsed = try {
            json.decodeFromString<RecordingSearch>(body)
        } catch (e: IllegalArgumentException) { // SerializationException is one
            return null
        }
        return parsed.recordings
            .filter { it.id.isNotBlank() && it.title.isNotBlank() }
            .take(MAX_CANDIDATES)
            .sortedWith(
                compareByDescending<Rec> { it.score }.thenBy { rec ->
                    val len = rec.length
                    if (durationMs > 0 && len != null) abs(len - durationMs) else Long.MAX_VALUE
                },
            )
            .map { toCandidate(it, album) }
    }

    private fun titleKey(s: String) = s.trim().lowercase().replace(WHITESPACE, " ")

    private fun credit(list: List<Credit>): String =
        list.joinToString("") { (it.name ?: it.artist?.name).orEmpty() + it.joinphrase.orEmpty() }.trim()

    private fun toRelease(r: Release): MbRelease = MbRelease(
        mbid = r.id,
        title = r.title.trim(),
        artist = credit(r.artistCredit),
        year = r.date?.take(4)?.toIntOrNull()?.takeIf { it in 1..9999 },
        trackCount = (r.trackCount ?: r.media.sumOf { it.trackCount ?: it.tracks.size }.takeIf { it > 0 })?.takeIf { it > 0 },
        country = r.country?.trim()?.takeIf { it.isNotEmpty() },
        format = r.media.mapNotNull { it.format?.trim()?.takeIf { f -> f.isNotEmpty() } }.distinct().joinToString(" + ").ifEmpty { null },
        score = r.score,
    )

    private fun parseReleases(body: String): List<MbRelease>? {
        val parsed = try {
            json.decodeFromString<ReleaseSearch>(body)
        } catch (e: IllegalArgumentException) {
            return null
        }
        return parsed.releases.filter { MBID.matches(it.id) && it.title.isNotBlank() }.take(RELEASE_SEARCH_LIMIT).map(::toRelease)
    }

    private fun parseTracklist(body: String): MbTracklist? {
        val r = try {
            json.decodeFromString<Release>(body)
        } catch (e: IllegalArgumentException) {
            return null
        }
        if (!MBID.matches(r.id) || r.title.isBlank()) return null
        val tracks = r.media.mapIndexed { i, m -> (m.position?.takeIf { it > 0 } ?: (i + 1)) to m }
            .sortedBy { it.first }
            .flatMap { (disc, m) ->
                m.tracks.mapIndexed { j, t ->
                    MbTrack(disc, t.position?.takeIf { it > 0 } ?: (j + 1), (t.title.ifBlank { t.recording?.title.orEmpty() }).trim())
                }
            }
        if (tracks.isEmpty() || tracks.any { it.title.isEmpty() }) return null
        val ordered = tracks.sortedWith(compareBy({ it.disc }, { it.position }))
        return MbTracklist(toRelease(r).copy(trackCount = ordered.size), ordered)
    }

    private fun toCandidate(r: Rec, album: String): MbCandidate {
        // The album that was searched for, when the recording is on it, else any. Of those the earliest dated release
        // (an original over later reissues); an undated one only if nothing is dated.
        val all = r.releases.filter { it.id.isNotBlank() }
        val wanted = titleKey(album)
        val valid = all.filter { wanted.isNotEmpty() && titleKey(it.title) == wanted }.ifEmpty { all }
        val release = valid.filter { !it.date.isNullOrBlank() }.minByOrNull { it.date.orEmpty() } ?: valid.firstOrNull()
        val medium = release?.media?.firstOrNull { it.track.isNotEmpty() }
        return MbCandidate(
            recordingMbid = r.id,
            title = r.title.trim(),
            artist = credit(r.artistCredit),
            album = release?.title?.trim().orEmpty(),
            year = release?.date?.take(4)?.toIntOrNull()?.takeIf { it in 1..9999 },
            releaseMbid = release?.id,
            track = medium?.track?.firstOrNull()?.number?.trim()?.toIntOrNull()?.takeIf { it > 0 },
            disc = medium?.position?.takeIf { it > 0 },
            score = r.score,
        )
    }

    private fun parseCovers(body: String): List<CoverImage>? {
        val parsed = try {
            json.decodeFromString<CoverIndex>(body)
        } catch (e: IllegalArgumentException) {
            return null
        }
        return parsed.images
            .filter { it.front && it.approved }
            .mapNotNull { img ->
                val thumb = img.thumbnails["250"] ?: img.thumbnails["small"] ?: img.thumbnails["500"] ?: img.image
                val full = img.thumbnails["500"] ?: img.thumbnails["large"] ?: img.image
                if (thumb.isBlank() || full.isBlank()) null else CoverImage(img.id, thumb, full)
            }
            .take(MAX_COVERS)
    }

    /** https only; the image URLs come from a JSON answer, so they must stay on the expected hosts. */
    private fun safeImageUrl(url: String): String? {
        val https = if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url
        if (!https.startsWith("https://")) return null
        val host = try { Url(https).host.lowercase() } catch (e: IllegalArgumentException) { return null }
        val ok = host == "coverartarchive.org" || host == "archive.org" || host.endsWith(".archive.org") ||
            host == Url(coverBaseUrl).host.lowercase()
        return https.takeIf { ok }
    }

    companion object {
        const val MAX_CANDIDATES = 5
        const val MAX_COVERS = 4
        const val RELEASE_SEARCH_LIMIT = 10
        const val MAX_IMAGE_BYTES = 8 * 1024 * 1024
        private val MBID = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
        private val WHITESPACE = Regex("\\s+")

        /** Search answers, hits and empty results alike, are kept 7 days so a corrected MusicBrainz entry shows up. */
        const val SEARCH_TTL_MS = 7L * 24 * 3_600_000
        const val MISS_TTL_MS = 7L * 24 * 3_600_000
        const val COVER_HIT_TTL_MS = 90L * 24 * 3_600_000
        const val COVER_MISS_TTL_MS = 30L * 24 * 3_600_000
    }
}

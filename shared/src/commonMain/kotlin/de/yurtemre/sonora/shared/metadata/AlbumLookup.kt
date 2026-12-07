package de.yurtemre.sonora.shared.metadata

import de.yurtemre.sonora.shared.library.BatchTagFields

/** How well a MusicBrainz release fits the album in the library. */
enum class MatchQuality { Strong, Good, Weak }

/** A release with the app's own fit score (0..1) and quality bucket. */
data class ScoredRelease(
    val release: MbRelease,
    val fit: Double,
    val quality: MatchQuality,
    /** True/false when both track counts are known, null when MusicBrainz gave none. */
    val trackCountMatches: Boolean?,
)

/** A library track as the matcher needs it, in album order. [disc] and [track] are null when untagged. */
data class LocalTrack(val songId: Long, val title: String, val disc: Int?, val track: Int?)

sealed interface TrackMatch {
    /** Count and order agree: [titles] maps each song id to the MusicBrainz title at the same position. */
    data class Matched(val titles: Map<Long, String>) : TrackMatch

    data class CountDiffers(val local: Int, val remote: Int) : TrackMatch

    /** Same count, but a tagged track or disc number sits at a different place than in the release. */
    data object OrderDiffers : TrackMatch
}

/**
 * Pure logic of the album lookup (ROADMAP §3.1): ranking release candidates and deciding whether a release's track list
 * lines up with the album's files. Nothing here touches the network or a file.
 */
object AlbumLookup {
    const val MAX_CHOICES = 5
    private const val STRONG = 0.85
    private const val GOOD = 0.60

    /**
     * The best [MAX_CHOICES] of [releases] for the album [albumName] by [albumArtist] with [localTrackCount] tracks.
     * Fit = MusicBrainz score 50 %, album title similarity 25 %, artist similarity 15 % (left out when the library has
     * no usable album artist), equal track count 10 % (left out when either count is unknown); the weights of the parts
     * that apply are renormalised. Ties keep MusicBrainz order.
     */
    fun rank(releases: List<MbRelease>, albumName: String, albumArtist: String, localTrackCount: Int): List<ScoredRelease> {
        val useArtist = albumArtist.isNotBlank() && !albumArtist.trim().equals("various artists", ignoreCase = true)
        return releases.map { r ->
            val countKnown = r.trackCount != null && localTrackCount > 0
            val countMatches = if (countKnown) r.trackCount == localTrackCount else null
            var sum = 0.5 * (r.score.coerceIn(0, 100) / 100.0) + 0.25 * similarity(albumName, r.title)
            var weight = 0.75
            if (useArtist) {
                sum += 0.15 * similarity(albumArtist, r.artist)
                weight += 0.15
            }
            if (countMatches != null) {
                sum += if (countMatches) 0.10 else 0.0
                weight += 0.10
            }
            val fit = (sum / weight).coerceIn(0.0, 1.0)
            val quality = when {
                fit >= STRONG -> MatchQuality.Strong
                fit >= GOOD -> MatchQuality.Good
                else -> MatchQuality.Weak
            }
            ScoredRelease(r, fit, quality, countMatches)
        }.sortedByDescending { it.fit }.take(MAX_CHOICES)
    }

    /**
     * Lines [local] (album order: disc, then track) up with [remote] (disc, then position). Titles are offered only
     * when the counts are equal and no tagged number contradicts the order: a local track number must equal the
     * release's position on that disc or its running number over the whole album (some taggers number across discs),
     * and a local disc number must equal the release's disc.
     */
    fun matchTracks(local: List<LocalTrack>, remote: List<MbTrack>): TrackMatch {
        if (local.size != remote.size) return TrackMatch.CountDiffers(local.size, remote.size)
        if (local.isEmpty()) return TrackMatch.CountDiffers(0, 0)
        val ordered = remote.sortedWith(compareBy({ it.disc }, { it.position }))
        local.forEachIndexed { i, l ->
            val r = ordered[i]
            if (l.disc != null && l.disc != r.disc) return TrackMatch.OrderDiffers
            if (l.track != null && l.track != r.position && l.track != i + 1) return TrackMatch.OrderDiffers
        }
        return TrackMatch.Matched(local.indices.associate { local[it].songId to ordered[it].title })
    }

    /**
     * What an accepted release writes: album, album artist and year (blank when MusicBrainz has none, which keeps each
     * song's value). Titles go separately, per song, from [TrackMatch.Matched].
     */
    fun fieldsFor(release: MbRelease): BatchTagFields = BatchTagFields(
        album = release.title,
        albumArtist = release.artist,
        year = release.year?.toString().orEmpty(),
    )

    /** 0..1: 1 for equal text after normalising, 0.8 when one contains the other, else the shared-word share. */
    internal fun similarity(a: String, b: String): Double {
        val x = normalize(a)
        val y = normalize(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        if (x.contains(y) || y.contains(x)) return 0.8
        val tx = x.split(' ').toSet()
        val ty = y.split(' ').toSet()
        val inter = tx.intersect(ty).size
        val union = tx.union(ty).size
        return if (union == 0) 0.0 else inter.toDouble() / union * 0.8
    }

    /** Lower case, letters and digits only, single spaces. */
    internal fun normalize(s: String): String =
        s.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").trim().replace(Regex(" +"), " ")
}

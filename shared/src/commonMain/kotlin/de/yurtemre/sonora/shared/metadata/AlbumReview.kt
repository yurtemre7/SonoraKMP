package de.yurtemre.sonora.shared.metadata

import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.library.TrackNumbers
import de.yurtemre.sonora.shared.model.AlbumGroup
import kotlinx.serialization.Serializable

/** Where an album stands in the batch lookup's review list (D-118). */
@Serializable
enum class ReviewStatus {
    /** A Strong or Good release was found and waits for Apply or Skip. */
    Pending,

    /** No release, or only a Weak one: the ranked list is kept for *Search yourself*. */
    NoMatch,

    /** Written after the owner confirmed the batch tag preview. */
    Applied,

    /** Dismissed by the owner; not looked up again unless they choose *Look up again*. */
    Skipped,
}

/** A MusicBrainz release as stored in the review list. */
@Serializable
data class StoredRelease(
    val mbid: String,
    val title: String,
    val artist: String,
    val year: Int? = null,
    val trackCount: Int? = null,
    val country: String? = null,
    val format: String? = null,
    val score: Int = 0,
    val fit: Double = 0.0,
    val quality: MatchQuality = MatchQuality.Weak,
    val trackCountMatches: Boolean? = null,
) {
    fun toScored(): ScoredRelease = ScoredRelease(
        MbRelease(mbid, title, artist, year, trackCount, country, format, score), fit, quality, trackCountMatches,
    )

    companion object {
        fun of(s: ScoredRelease) = StoredRelease(
            s.release.mbid, s.release.title, s.release.artist, s.release.year, s.release.trackCount,
            s.release.country, s.release.format, s.release.score, s.fit, s.quality, s.trackCountMatches,
        )
    }
}

@Serializable
data class StoredTrack(val disc: Int, val position: Int, val title: String)

/**
 * One album in the review list. [songIds] are the album's song ids at lookup time, sorted; [tracks] is the best
 * release's track list when it was loaded (Strong or Good only). [coverImageUrl] is the 500 px front image, fetched
 * only when the owner applies the cover; its 250 px preview is kept by the store next to the entry.
 */
@Serializable
data class AlbumReview(
    val key: String,
    val albumName: String,
    val albumArtist: String,
    val songIds: List<Long>,
    val status: ReviewStatus,
    val choices: List<StoredRelease> = emptyList(),
    val tracks: List<StoredTrack>? = null,
    val coverImageUrl: String? = null,
    val lookedUpAtMs: Long = 0,
    /** The [AlbumLookupRun.id] that stored this row, so a resumed run counts it once. */
    val runId: String? = null,
) {
    val best: StoredRelease? get() = choices.firstOrNull()

    /** True while the row waits for the owner (Pending or No match). */
    val open: Boolean get() = status == ReviewStatus.Pending || status == ReviewStatus.NoMatch

    /** The release's track list as the single lookup's [MbTracklist], or null when none was loaded. */
    fun tracklist(): MbTracklist? {
        val b = best ?: return null
        val t = tracks ?: return null
        return MbTracklist(b.toScored().release, t.map { MbTrack(it.disc, it.position, it.title) })
    }

    /** False when the album's songs in the library are no longer the ones that were looked up. */
    fun matches(current: AlbumGroup?): Boolean = current != null && sortedIds(current) == songIds

    companion object {
        fun sortedIds(album: AlbumGroup): List<Long> = album.songs.map { it.id }.sorted()
    }
}

/** The album's tracks in album order, as [AlbumLookup.matchTracks] needs them (same as the single lookup sheet). */
fun AlbumGroup.localTracks(): List<LocalTrack> = AlbumGrouper.sortTracks(songs).map { s ->
    val (disc, track) = TrackNumbers.split(s.trackNumber)
    LocalTrack(s.id, s.title, s.discNumber ?: disc, track)
}

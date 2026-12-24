package de.yurtemre.sonora.shared.metadata

import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.library.BatchField
import de.yurtemre.sonora.shared.library.BatchTagEdit
import de.yurtemre.sonora.shared.library.FieldChange
import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.library.TrackNumbers
import de.yurtemre.sonora.shared.model.AlbumGroup
import kotlinx.serialization.Serializable

/** Where an album stands in the batch lookup's review list (D-118). */
@Serializable
enum class ReviewStatus {
    /** A Strong or Good release with this album's songs was found and waits for Apply or Skip. */
    Pending,

    /** No release, or only Weak ones or ones with other songs: the ranked list is kept for *Search yourself*. */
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
 * release's track list when it was loaded (Strong or Good only). [coverImageUrl] is the chosen 500 px front image (the
 * first one until the owner picks another, [chooseCover]), fetched only when the owner applies the cover; its 250 px
 * preview is kept by the store next to the entry. [covers] are all front images the release offers, [coverImageUrl]
 * among them; empty in rows stored before D-124.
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
    val covers: List<CoverImage> = emptyList(),
    val lookedUpAtMs: Long = 0,
    /** The [AlbumLookupRun.id] that stored this row, so a resumed run counts it once. */
    val runId: String? = null,
) {
    val best: StoredRelease? get() = choices.firstOrNull()

    /** True while the row waits for the owner (Pending or No match). */
    val open: Boolean get() = status == ReviewStatus.Pending || status == ReviewStatus.NoMatch

    /** True when there is more than one front cover to pick from. */
    val hasCoverChoice: Boolean get() = coverImageUrl != null && covers.size > 1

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

/**
 * What *Apply* on a review row would offer for its album now (D-118), from the library's current songs. [fields] are
 * album, album artist and year changes (before: the album's distinct current values, joined); [titleChanges] counts
 * songs whose title changes. A value equal to every song's apart from letter case, diacritics or spacing
 * ([BatchTagEdit.sameText]) is already fine and is left out, as the batch preview leaves it out. Tags are offered only
 * when the track list lines up ([match] is [TrackMatch.Matched]), as in the single lookup sheet; a found cover is
 * offered either way, except when the songs are another record's ([otherAlbum]): then nothing is. [quality] is the
 * match label for the songs as they are now, so rows stored before titles were compared (D-135) are judged again.
 */
data class ReviewProposal(
    val fields: List<FieldChange>,
    val titleChanges: Int,
    /** Null when no track list was loaded. */
    val match: TrackMatch?,
    val coverOffered: Boolean,
    val quality: MatchQuality,
) {
    /** The release has other songs than the album: nothing of it may be applied. */
    val otherAlbum: Boolean get() = match is TrackMatch.TitlesDiffer
    val tagsOffered: Boolean get() = match is TrackMatch.Matched
    val hasTagChanges: Boolean get() = tagsOffered && (fields.isNotEmpty() || titleChanges > 0)

    /** *Apply* has something to write: a tag change or a cover. */
    val canApply: Boolean get() = hasTagChanges || coverOffered

    /** The release lines up and every value already matches the files (apart from case and diacritics). */
    val alreadyMatches: Boolean get() = tagsOffered && !hasTagChanges && !coverOffered
}

/** The [ReviewProposal] for [album] (the album's songs in the library now), or null when there is no best release. */
fun AlbumReview.proposal(album: AlbumGroup): ReviewProposal? {
    val best = best ?: return null
    val match = tracklist()?.let { AlbumLookup.matchTracks(album.localTracks(), it.tracks) }
    val fields = if (match !is TrackMatch.Matched) emptyList() else buildList {
        fun text(field: BatchField, new: String, current: (de.yurtemre.sonora.shared.model.Song) -> String?, unknown: (String?) -> Boolean) {
            val n = new.trim()
            if (n.isEmpty()) return
            val values = album.songs.map { current(it)?.trim().orEmpty() }
            if (values.all { BatchTagEdit.sameText(it, n) }) return
            val before = values.filter { it.isNotEmpty() && !unknown(it) }.distinct().joinToString(", ")
            add(FieldChange(field, before, n))
        }
        text(BatchField.Album, best.title, { it.album }, Placeholders::isUnknownAlbum)
        text(BatchField.AlbumArtist, best.artist, { it.albumArtist }, Placeholders::isUnknownArtist)
        best.year?.takeIf { it > 0 }?.let { y ->
            if (album.songs.any { it.year != y }) {
                val before = album.songs.mapNotNull { s -> s.year?.takeIf { it > 0 } }.distinct().sorted().joinToString(", ")
                add(FieldChange(BatchField.Year, before, y.toString()))
            }
        }
    }
    val titleChanges = (match as? TrackMatch.Matched)?.let { m ->
        album.songs.count { s -> m.titles[s.id]?.let { t -> t.isNotBlank() && !BatchTagEdit.sameText(t, s.title) } == true }
    } ?: 0
    return ReviewProposal(
        fields, titleChanges, match,
        coverOffered = coverImageUrl != null && match !is TrackMatch.TitlesDiffer,
        quality = AlbumLookup.quality(best.quality, match),
    )
}

package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.SongStats
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * Why a song was picked, as data: a [kind] plus the parameters that kind needs. The UI turns it into a
 * localized sentence; nothing here is user-visible text. Parameters not used by a kind keep their defaults.
 */
data class PickReason(
    val kind: Kind,
    /** [Kind.FavouriteNotPlayedSince]: whole months; [Kind.NewlyAdded]: days; [Kind.PlayedOften]: plays. */
    val count: Int = 0,
    /** [Kind.FrequentlyPlayedAtThisTime]. */
    val slot: TimeOfDayMix.Slot? = null,
    /** [Kind.SameArtistAsRecent]: artist; [Kind.SameAlbumAsRecent]: album. */
    val name: String? = null,
) {
    enum class Kind {
        FavouriteNotPlayedSince,
        FavouriteNeverPlayed,
        FrequentlyPlayedAtThisTime,
        SameArtistAsRecent,
        SameAlbumAsRecent,
        NewlyAdded,
        PlayedOften,
        NeverPlayed,
    }
}

/**
 * Explains picks from local data only (library, favourites, play stats); no network, nothing stored.
 * Reasons are tried in priority order and the first that applies wins; a song none applies to has no reason.
 */
object PickReasons {
    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val NOT_PLAYED_DAYS = 30L
    private const val NEW_DAYS = 30L
    private const val RECENT_DAYS = 3L
    private const val SLOT_MIN_PLAYS = 3
    private const val OFTEN_PLAYS = 5

    /** Reason for one [song]; see [explainAll]. */
    fun explain(song: Song, library: List<Song>, stats: StatsSnapshot, nowMs: Long, zone: TimeZone): PickReason? =
        explainAll(listOf(song), library, stats, nowMs, zone)[song.id]

    /**
     * Reasons for [picks], keyed by song id (songs without a reason are absent). [library] is searched for the
     * songs played in the last 3 days, which drive the same-artist and same-album reasons.
     */
    fun explainAll(
        picks: List<Song>,
        library: List<Song>,
        stats: StatsSnapshot,
        nowMs: Long,
        zone: TimeZone,
    ): Map<Long, PickReason> {
        if (picks.isEmpty()) return emptyMap()
        val slot = TimeOfDayMix.slotFor(Instant.fromEpochMilliseconds(nowMs).toLocalDateTime(zone).hour)
        val recent = library.asSequence()
            .mapNotNull { s ->
                val last = stats.songs[s.id]?.lastPlayedAtMs ?: return@mapNotNull null
                if (nowMs - last in 0..RECENT_DAYS * DAY_MS) s to last else null
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .toList()
        val out = HashMap<Long, PickReason>()
        for (song in picks) {
            val reason = reasonFor(song, stats.songs[song.id], recent, slot, nowMs)
            if (reason != null) out[song.id] = reason
        }
        return out
    }

    private fun reasonFor(song: Song, st: SongStats?, recent: List<Song>, slot: TimeOfDayMix.Slot, nowMs: Long): PickReason? {
        val plays = st?.plays ?: 0
        val last = st?.lastPlayedAtMs
        if (song.isFavorite) {
            if (last == null) return PickReason(PickReason.Kind.FavouriteNeverPlayed)
            val days = (nowMs - last) / DAY_MS
            if (days >= NOT_PLAYED_DAYS) {
                return PickReason(PickReason.Kind.FavouriteNotPlayedSince, count = (days / NOT_PLAYED_DAYS).toInt())
            }
        }
        if (st != null && st.slotPlays.of(slot.ordinal) >= SLOT_MIN_PLAYS && slot.ordinal == bestSlot(st)) {
            return PickReason(PickReason.Kind.FrequentlyPlayedAtThisTime, slot = slot)
        }
        val others = recent.filter { it.id != song.id }
        if (!Placeholders.isUnknownArtist(song.artist)) {
            others.firstOrNull { it.artistLower == song.artistLower }
                ?.let { return PickReason(PickReason.Kind.SameArtistAsRecent, name = song.artist.trim()) }
        }
        if (!Placeholders.isUnknownAlbum(song.album)) {
            others.firstOrNull { it.albumLower == song.albumLower }
                ?.let { return PickReason(PickReason.Kind.SameAlbumAsRecent, name = song.album.trim()) }
        }
        val added = song.dateAddedMs
        if (plays <= 1 && added != null && nowMs - added in 0..NEW_DAYS * DAY_MS) {
            return PickReason(PickReason.Kind.NewlyAdded, count = ((nowMs - added) / DAY_MS).toInt() + 1)
        }
        if (plays >= OFTEN_PLAYS) return PickReason(PickReason.Kind.PlayedOften, count = plays)
        if (plays == 0) return PickReason(PickReason.Kind.NeverPlayed)
        return null
    }

    /** Ordinal of the slot with the most recorded plays; the earliest slot wins ties. */
    private fun bestSlot(st: SongStats): Int =
        (0..3).maxByOrNull { st.slotPlays.of(it) * 10 + (3 - it) } ?: 0
}

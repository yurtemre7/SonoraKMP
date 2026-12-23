package de.yurtemre.sonora.shared.repo.api

import de.yurtemre.sonora.shared.library.cue.CueRange
import kotlinx.coroutines.flow.Flow

/** A song the bulk suggestion pass may look at: its id, path (for the D-49 relink) and file length. */
data class CueSubject(val songId: Long, val filePath: String, val durationMs: Long)

/** A suggestion accepted at [startMs] (file ms), the suggested start or a nudged one. */
data class CueAccept(val songId: Long, val filePath: String, val startMs: Long)

/** User-set cue points (roadmap rank 42). Songs without a cue are absent. In backups and device sync (BAK-07). */
interface CueRepository {
    /** songId → the user's cue range. */
    val userCues: Flow<Map<Long, CueRange>>

    /** The user's cues of [songIds] (one query per batch); songs without a cue are absent. */
    suspend fun userCues(songIds: List<Long>): Map<Long, CueRange>

    /** Stores [range] as the user's cue of the song; null clears it. [filePath] enables the D-49 relink. */
    suspend fun setUserCue(songId: Long, filePath: String, range: CueRange?)

    /**
     * Start offset (file ms) suggested from skip history, or null. Computed on demand (never on the playback path):
     * stores a `suggested` row when the rule fires and the song has no user cue and no dismissal.
     */
    suspend fun suggestedStart(songId: Long, filePath: String, durationMs: Long): Long?

    /**
     * Bulk form of [suggestedStart] for the review screen (D-122): songId → suggested start for every song of [songs]
     * that has a stored suggestion or a fresh hit of the rule, and no user cue and no dismissal. One query for the
     * stored suggestions, then the skips of the given songs without a cue row, grouped by song (900 songs per query); fresh hits are stored as
     * `suggested` rows, as [suggestedStart] does. CUE virtual tracks (negative ids) are never suggested.
     */
    suspend fun suggestedStarts(songs: List<CueSubject>): Map<Long, Long>

    /** Turns the stored suggestion into the user's start cue. */
    suspend fun acceptSuggestion(songId: Long, filePath: String)

    /**
     * Turns the stored suggestion into the user's start cue at [startMs] (the suggestion, possibly nudged). Does
     * nothing and returns false when the song has no stored suggestion (accepted, dismissed or a user cue meanwhile).
     */
    suspend fun acceptSuggestion(songId: Long, filePath: String, startMs: Long): Boolean

    /**
     * [acceptSuggestion] with an explicit start for each of [items], in one write transaction; returns the ids that
     * were accepted (the rest were already accepted, dismissed or given a user cue elsewhere).
     */
    suspend fun acceptSuggestions(items: List<CueAccept>): Set<Long>

    /** Drops the suggestion and remembers the dismissal so it is not suggested again. */
    suspend fun dismissSuggestion(songId: Long, filePath: String)

    suspend fun clearAll()
}

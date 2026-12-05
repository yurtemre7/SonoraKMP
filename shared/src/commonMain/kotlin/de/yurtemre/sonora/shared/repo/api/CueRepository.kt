package de.yurtemre.sonora.shared.repo.api

import de.yurtemre.sonora.shared.library.cue.CueRange
import kotlinx.coroutines.flow.Flow

/** User-set cue points (roadmap rank 42). Songs without a cue are absent. Not part of backup v1. */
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

    /** Turns the stored suggestion into the user's start cue. */
    suspend fun acceptSuggestion(songId: Long, filePath: String)

    /** Drops the suggestion and remembers the dismissal so it is not suggested again. */
    suspend fun dismissSuggestion(songId: Long, filePath: String)

    suspend fun clearAll()
}

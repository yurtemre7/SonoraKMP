package de.yurtemre.sonora.shared.repo.api

import de.yurtemre.sonora.shared.library.PodcastRule
import kotlinx.coroutines.flow.Flow

/** The user's own choices of what is a podcast and what is a song. The songs themselves: [LibraryRepository.podcasts]. */
interface PodcastRepository {
    val rule: Flow<PodcastRule>

    /**
     * Files the user has not looked at yet and has not put off: podcasts by their length alone, which may be songs.
     * Empty once each has been confirmed, moved or put off; a new one brings the reminder back.
     */
    val toRemind: Flow<List<String>>

    /** Makes the files at [paths] podcasts, or songs. Returns what was chosen for them before, for [undo]. */
    suspend fun choose(paths: Collection<String>, podcast: Boolean): Map<String, Boolean?>

    /** Puts back what [choose] returned; null = nothing had been chosen. */
    suspend fun undo(before: Map<String, Boolean?>)

    /** "Later": no reminder for the files waiting now. They stay marked as not looked at. */
    suspend fun putOff()

    suspend fun clearAll()
}

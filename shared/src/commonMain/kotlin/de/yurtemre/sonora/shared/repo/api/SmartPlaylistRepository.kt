package de.yurtemre.sonora.shared.repo.api

import de.yurtemre.sonora.shared.library.SmartPlaylist
import kotlinx.coroutines.flow.Flow

/** User-defined rule-based playlists (roadmap rank 38). Only the rules are stored; songs are evaluated live. */
interface SmartPlaylistRepository {
    /** In creation order. */
    val playlists: Flow<List<SmartPlaylist>>

    /** Creates the list when [list]'s id is blank or unknown, otherwise updates it in place. Returns the stored list. */
    suspend fun save(list: SmartPlaylist): SmartPlaylist
    suspend fun delete(id: String)
    suspend fun clearAll()
}

package de.yurtemre.sonora.jam

import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Songs fetched from a Jam host for this Jam only: cached files that are not in the library. The playback service and
 * the UI's queue resolve song ids against the library, so they look here for the ones it doesn't know. In memory;
 * emptied (with the files) when the Jam ends.
 */
class JamFetchedSongs {
    private val _songs = MutableStateFlow<Map<Long, Song>>(emptyMap())
    val songs: StateFlow<Map<Long, Song>> = _songs.asStateFlow()

    /** Never reused while the app runs: the playback queue caches songs by id, also from an earlier Jam. */
    private var nextId = FIRST_ID

    /** Adds the song [build] makes for a new temporary id. */
    fun add(build: (id: Long) -> Song): Song = build(nextId--).also { song -> _songs.update { it + (song.id to song) } }

    operator fun get(id: Long): Song? = _songs.value[id]

    fun clear() { _songs.value = emptyMap() }

    private companion object {
        /** Below zero, so never a MediaStore id. */
        const val FIRST_ID = -1_000_000L
    }
}

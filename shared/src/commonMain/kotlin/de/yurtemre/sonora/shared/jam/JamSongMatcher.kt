package de.yurtemre.sonora.shared.jam

import de.yurtemre.sonora.shared.backup.SongMatcher
import de.yurtemre.sonora.shared.model.Song
import kotlin.math.abs

/**
 * Finds the local library song for a Jam song: title+artist (normalised like backup restore), duration within 2 s.
 * Reads [library] once, on the first [match]: a host's queue can be as long as its library, so matching must not go
 * through every song of this phone for each one.
 */
class JamSongMatcher(library: List<Song>) {
    private val byTitleAndArtist: Map<Pair<String, String>, List<Song>> by lazy(LazyThreadSafetyMode.NONE) {
        library.groupBy { key(it.title, it.artist) }
    }

    fun match(jam: JamSong): Song? {
        val candidates = byTitleAndArtist[key(jam.title, jam.artist)] ?: return null
        val album = SongMatcher.norm(jam.album)
        return candidates
            .filter { abs(it.durationMs - jam.durationMs) <= SongMatcher.DURATION_TOLERANCE_MS }
            .minWithOrNull(
                compareBy<Song> { if (SongMatcher.norm(it.album) == album) 0 else 1 }
                    .thenBy { abs(it.durationMs - jam.durationMs) }
                    .thenBy { it.filePath }
                    .thenBy { it.id },
            )
    }

    private fun key(title: String, artist: String) = SongMatcher.norm(title) to SongMatcher.norm(artist)
}

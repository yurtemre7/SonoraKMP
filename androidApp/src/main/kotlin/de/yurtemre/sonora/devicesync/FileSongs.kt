package de.yurtemre.sonora.devicesync

import de.yurtemre.sonora.shared.devicesync.AudioMeta
import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import kotlinx.coroutines.flow.first

/** An audio file of the library and the tracks a CUE sheet splits it into (empty for an ordinary song). */
data class FileSong(val song: Song, val cueTracks: List<Song> = emptyList())

/**
 * The library as files, which is what device sync copies, replaces and deletes. [LibraryRepository.allSongs] lists the
 * tracks of a CUE album in place of its file, each with the path of the whole album.
 */
suspend fun LibraryRepository.fileSongs(): List<FileSong> {
    val (tracks, files) = allSongs.first().partition { CueVirtualSongs.isVirtual(it.id) }
    return files.map { FileSong(it) } +
        tracks.groupBy { it.filePath }.mapNotNull { (path, t) -> getSongByPath(path)?.let { FileSong(it, t) } }
}

internal fun Song.audioMeta() = AudioMeta(title, artist, album, durationMs)

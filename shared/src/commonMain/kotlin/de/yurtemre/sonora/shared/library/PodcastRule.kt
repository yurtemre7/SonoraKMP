package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.queue.ResumeRule

/**
 * Which files are podcasts (PLAY-30, LIB-34): what the user chose for a file ([choices], by path), else an estimate from
 * its length ([minutes], the setting; 0 = no estimate). Podcasts have a section of their own instead of a place in the
 * library, and their position is remembered.
 */
data class PodcastRule(val choices: Map<String, Boolean> = emptyMap(), val minutes: Int = 0) {
    /** Tracks of a CUE sheet never are: they are the songs of an album that happens to be one long file. */
    fun isPodcast(song: Song): Boolean = !CueVirtualSongs.isVirtual(song.id) &&
        (choices[song.filePath] ?: ResumeRule.isLong(song.durationMs, minutes))

    /** A podcast by its length alone: it may be a song, so the user is asked to look at it. */
    fun isUnchecked(song: Song): Boolean = song.filePath !in choices && isPodcast(song)
}

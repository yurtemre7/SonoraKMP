package de.yurtemre.sonora.loudness

import de.yurtemre.sonora.shared.audio.loudness.LoudnessScanRunner
import de.yurtemre.sonora.shared.library.PodcastRule
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Finds the moments of the song on Now playing right away, also on battery (D-168), and then those of the next one, so that
 * they are there when it starts (D-170). One song costs little. Not in battery saver, and not when the analysis is off.
 * Goes on when the screen is left. [scope] runs on one thread, the one [request] is called on.
 */
class PlayingSongAnalysis(
    private val settings: SettingsRepository,
    private val podcasts: Flow<PodcastRule>,
    private val runner: LoudnessScanRunner,
    private val scope: CoroutineScope,
    private val batterySaver: () -> Boolean,
) {
    private val _analysing = MutableStateFlow<String?>(null)
    /** Path of the file that is being analysed. */
    val analysing: StateFlow<String?> = _analysing.asStateFlow()

    private var wanted = emptyList<Song>()
    private var running: Song? = null
    private var job: Job? = null

    /** What to analyse now, in this order; replaces the last request, but a song that is still asked for goes on. */
    fun request(songs: List<Song>) {
        wanted = songs
        if (job?.isActive == true && (running == null || songs.any { it.isSameFile(running) })) return
        job?.cancel()
        running = null
        job = scope.launch {
            delay(SETTLE_MS) // a song that is only skipped past is never decoded
            val seen = HashSet<Song>()
            while (true) {
                val song = wanted.firstOrNull { it !in seen } ?: break
                seen += song
                running = song
                analyse(song)
                running = null
            }
        }
    }

    /**
     * Analyses [song] because the person asked for it in its menu, whatever is known about it, the switch and the battery
     * saver say (D-171). The result is false when the file could not be read. [playing]: its volume must not change now.
     */
    fun analyseNow(song: Song, playing: Boolean): Deferred<Boolean> = scope.async {
        try {
            _analysing.value = song.filePath
            withContext(Dispatchers.IO) { runner.analyseAgain(song, withLoudness = !playing) }
        } finally {
            _analysing.compareAndSet(song.filePath, null)
        }
    }

    private suspend fun analyse(song: Song) {
        // A CUE track has no row of its own: its file is analysed as a whole by the background job.
        if (song.id < 0 || batterySaver() || !settings.settings.first().scanLoudness || podcasts.first().isPodcast(song)) return
        try {
            withContext(Dispatchers.IO) { runner.runOne(song) { _analysing.value = song.filePath } } // blocking CPU work
        } finally {
            _analysing.compareAndSet(song.filePath, null)
        }
    }

    private fun Song.isSameFile(other: Song?) = filePath == other?.filePath && lastModifiedMs == other.lastModifiedMs && fileSize == other.fileSize

    private companion object {
        const val SETTLE_MS = 1_000L
    }
}

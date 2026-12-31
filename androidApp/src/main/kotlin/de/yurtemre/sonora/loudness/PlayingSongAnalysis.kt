package de.yurtemre.sonora.loudness

import de.yurtemre.sonora.shared.audio.loudness.LoudnessScanRunner
import de.yurtemre.sonora.shared.library.PodcastRule
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Finds the moments of the song on Now playing right away, also on battery (D-168): one song costs little, and its marks
 * are wanted now, not after the next night on the charger. Not in battery saver, and not when the analysis is off.
 */
class PlayingSongAnalysis(
    private val settings: SettingsRepository,
    private val podcasts: Flow<PodcastRule>,
    private val runner: LoudnessScanRunner,
    private val batterySaver: () -> Boolean,
) {
    /** Cancel it when the song or the screen changes; a song that is only skipped past is never decoded. */
    suspend fun analyse(song: Song) {
        delay(SETTLE_MS)
        // A CUE track has no row of its own: its file is analysed as a whole by the background job.
        if (song.id < 0 || batterySaver() || !settings.settings.first().scanLoudness || podcasts.first().isPodcast(song)) return
        withContext(Dispatchers.IO) { runner.runOne(song) } // blocking CPU work
    }

    private companion object {
        const val SETTLE_MS = 3_000L
    }
}

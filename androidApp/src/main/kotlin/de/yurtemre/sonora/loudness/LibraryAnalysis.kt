package de.yurtemre.sonora.loudness

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import de.yurtemre.sonora.shared.db.ScanCounts
import de.yurtemre.sonora.shared.db.SongDao
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** The analysis of the whole library, as Settings › Song analysis shows and steers it (D-171). */
class LibraryAnalysis(private val context: Context, private val songs: SongDao, private val settings: SettingsRepository) {
    enum class Run {
        /** Nothing is queued: all done, or switched off. */
        None,
        /** The automatic job waits until the phone charges and sits idle. */
        WaitsForCharger,
        /** "Analyse now" was tapped: it starts at once, or when the battery and the storage are no longer low. */
        Starting,
        Running,
    }

    val counts: Flow<ScanCounts> = songs.observeScanCounts()

    val run: Flow<Run> get() = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(R128Scheduling.UNIQUE).map { runOf(it) }

    /** Title of the song that is being analysed. */
    val current = MutableStateFlow<String?>(null)

    /** Analyses what waits, now and also on battery. */
    fun start() { R128Scheduling.scanNow(context) }

    suspend fun pause() = R128Scheduling.pause(context, goOnLater = settings.settings.first().scanLoudness)

    suspend fun retryFailed() {
        songs.retryFailedScans()
        start()
    }

    suspend fun startOver() {
        songs.restartScan()
        start()
    }

    private fun runOf(jobs: List<WorkInfo>): Run {
        val open = jobs.filter { !it.state.isFinished }
        return when {
            open.isEmpty() -> Run.None
            open.any { it.state == WorkInfo.State.RUNNING } -> Run.Running
            open.any { R128Scheduling.KEY_MANUAL in it.tags } -> Run.Starting
            else -> Run.WaitsForCharger
        }
    }
}

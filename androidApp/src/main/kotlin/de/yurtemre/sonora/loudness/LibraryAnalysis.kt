package de.yurtemre.sonora.loudness

import android.content.Context
import android.os.SystemClock
import androidx.work.WorkInfo
import androidx.work.WorkManager
import de.yurtemre.sonora.shared.audio.loudness.ScanPace
import de.yurtemre.sonora.shared.db.ScanCounts
import de.yurtemre.sonora.shared.db.SongDao
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest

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

    /** How many songs wait for their loudness, which is measured after the analysis and only while charging and idle (D-175). */
    val loudnessWaiting: Flow<Int> = songs.observePendingLoudness()

    /** The job measures loudness: it runs, but the song analysis does not. */
    private val measuring = MutableStateFlow(false)

    internal suspend fun loudnessWaits() = songs.countPendingLoudness() > 0

    internal suspend fun <T> measuring(block: suspend () -> T): T {
        measuring.value = true
        try {
            return block()
        } finally {
            measuring.value = false
        }
    }

    /** A long analysis is a chain of jobs; between two of them it still counts as running, for [HANDOVER_MS]. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val run: Flow<Run> get() = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(R128Scheduling.UNIQUE)
        .combine(measuring) { jobs, measuring -> runOf(jobs, measuring) }.distinctUntilChanged()
        .transformLatest {
            if (it != Run.Running && isHandover()) {
                emit(Run.Running)
                delay(HANDOVER_MS)
            }
            emit(it)
        }.distinctUntilChanged()

    private val _current = MutableStateFlow<List<String>>(emptyList())
    /** Titles of the songs that are being analysed. */
    val current: StateFlow<List<String>> = _current.asStateFlow()

    private val _speed = MutableStateFlow<ScanPace.Speed?>(null)
    /** How fast it goes, null until that is known. */
    val speed: StateFlow<ScanPace.Speed?> = _speed.asStateFlow()

    private val pace = ScanPace()
    /** A job has ended, and the next one of the same analysis should start before this time. */
    @Volatile private var nextJobByMs = 0L

    private fun isHandover() = SystemClock.elapsedRealtime() < nextJobByMs

    internal fun begin() {
        if (!isHandover()) {
            pace.reset()
            _speed.value = null
        }
        nextJobByMs = 0L
        pace.start(SystemClock.elapsedRealtime())
    }

    internal fun active(songs: List<Song>) { if (songs.isNotEmpty()) _current.value = songs.map { it.title } }

    internal fun finished(song: Song) { _speed.value = pace.finished(SystemClock.elapsedRealtime(), song.durationMs) }

    /** [continues]: what is shown stays until the next job takes over. */
    internal fun end(continues: Boolean) {
        nextJobByMs = if (continues) SystemClock.elapsedRealtime() + HANDOVER_MS else 0L
        pace.stop(SystemClock.elapsedRealtime())
        if (!continues) _current.value = emptyList()
    }

    /** Analyses what waits, now and also on battery. */
    fun start() { R128Scheduling.scanNow(context) }

    suspend fun pause() {
        nextJobByMs = 0L
        R128Scheduling.pause(context, goOnLater = settings.settings.first().let { it.scanLoudness || it.measureLoudness })
    }

    suspend fun retryFailed() {
        songs.retryFailedScans()
        start()
    }

    suspend fun startOver() {
        songs.restartScan()
        start()
    }

    private fun runOf(jobs: List<WorkInfo>, measuring: Boolean): Run {
        val open = jobs.filter { !it.state.isFinished }
        return when {
            open.isEmpty() -> Run.None
            measuring && open.any { it.state == WorkInfo.State.RUNNING } -> Run.None
            open.any { it.state == WorkInfo.State.RUNNING } -> Run.Running
            open.any { R128Scheduling.KEY_MANUAL in it.tags } -> Run.Starting
            else -> Run.WaitsForCharger
        }
    }

    private companion object {
        const val HANDOVER_MS = 5_000L
    }
}

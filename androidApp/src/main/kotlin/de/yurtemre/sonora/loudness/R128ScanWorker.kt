package de.yurtemre.sonora.loudness

import android.content.Context
import android.os.Process
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import de.yurtemre.sonora.shared.audio.loudness.LoudnessScanRunner
import de.yurtemre.sonora.shared.audio.loudness.LoudnessScanRunner.Outcome
import de.yurtemre.sonora.shared.audio.loudness.LoudnessScanRunner.Task
import de.yurtemre.sonora.shared.audio.loudness.ScanWorkers
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import org.koin.core.context.GlobalContext
import java.util.concurrent.Executors

/**
 * Two kinds of work in one job, so that they never compete for the phone (D-175). First the song analysis: moments, waveform,
 * tempo and energy. Then, only in the automatic job while the phone charges and sits idle, the EBU R128 loudness of
 * songs without a ReplayGain tag; a song that still needs both there is decoded once. Every song is stored as soon as it is
 * done, so a stop (constraints lost, app update, time budget) costs at most the songs in flight; the next run continues
 * with what is still pending. Several songs are in flight at once, as many as [ScanWorkers] allows at the moment (D-174).
 * Nothing is ever written to the audio files.
 */
class R128ScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val koin = GlobalContext.getOrNull() ?: return Result.success()
        val settings = koin.get<SettingsRepository>()
        val manual = inputData.getBoolean(R128Scheduling.KEY_MANUAL, false)
        val chosen = settings.settings.first()
        val loudness = !manual && chosen.measureLoudness
        val runner = koin.get<LoudnessScanRunner>()
        val library = koin.get<LibraryAnalysis>()
        val load = PhoneLoad(applicationContext)
        // Decoding is blocking CPU work.
        Executors.newFixedThreadPool(ScanWorkers.MAX, ::backgroundThread).asCoroutineDispatcher().use { threads ->
            suspend fun run(task: Task, onActive: (List<Song>) -> Unit = {}, onFinished: (Song) -> Unit = {}) = runner.run(
                { isStopped }, task, BUDGET_MS, workers = { ScanWorkers.count(load.now()) }, workerContext = threads,
                onActive = onActive, onFinished = onFinished,
            )

            if (manual || chosen.scanLoudness) {
                var heard = 0
                var goesOn = false
                library.begin()
                try {
                    val outcome = run(if (loudness) Task.AnalysisWithLoudness else Task.Analysis, library::active) {
                        heard++
                        library.finished(it)
                    }
                    // JobScheduler ends a job after about ten minutes: finish early and come back for the rest.
                    goesOn = outcome == Outcome.BudgetUsed
                    if (goesOn) R128Scheduling.continueAfter(applicationContext, manual)
                } finally {
                    library.end(goesOn)
                }
                if (goesOn || isStopped) return Result.success()
                // The loudness gets a job of its own after this one: with the whole time, and from "Analyse now" only on the charger.
                if (manual || heard > 0) {
                    if (chosen.measureLoudness && library.loudnessWaits()) R128Scheduling.continueAfter(applicationContext, manual = false)
                    return Result.success()
                }
            }
            if (loudness) {
                val outcome = library.measuring { run(Task.Loudness) }
                if (outcome == Outcome.BudgetUsed) R128Scheduling.continueAfter(applicationContext, manual = false)
            }
        }
        return Result.success()
    }

    private companion object {
        const val BUDGET_MS = 8 * 60 * 1000L

        /**
         * Gives way to playback and the screen. One step above "background": from there on Android would also keep the
         * thread on the slow cores.
         */
        fun backgroundThread(work: Runnable) = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE)
            work.run()
        }, "song-analysis")
    }
}

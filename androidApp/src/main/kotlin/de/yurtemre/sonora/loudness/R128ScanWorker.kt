package de.yurtemre.sonora.loudness

import android.content.Context
import android.os.Process
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import de.yurtemre.sonora.shared.audio.loudness.LoudnessScanRunner
import de.yurtemre.sonora.shared.audio.loudness.ScanWorkers
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import org.koin.core.context.GlobalContext
import java.util.concurrent.Executors

/**
 * Decodes songs once while the phone charges and idles and computes what is missing: the EBU R128 loudness of songs
 * without a ReplayGain tag, and the tempo (BPM) and energy of every song (D-108). Every song is stored as soon as it is
 * done, so a stop (constraints lost, app update, time budget) costs at most the songs in flight; the next run continues
 * with what is still pending. Several songs are in flight at once, as many as [ScanWorkers] allows at the moment (D-174).
 * Nothing is ever written to the audio files.
 */
class R128ScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val koin = GlobalContext.getOrNull() ?: return Result.success()
        val settings = koin.get<SettingsRepository>()
        val manual = inputData.getBoolean(R128Scheduling.KEY_MANUAL, false)
        if (!manual && !settings.settings.first().scanLoudness) return Result.success()
        val runner = koin.get<LoudnessScanRunner>()
        val library = koin.get<LibraryAnalysis>()
        val load = PhoneLoad(applicationContext)
        library.begin()
        var goesOn = false
        try {
            // Decoding is blocking CPU work.
            val outcome = Executors.newFixedThreadPool(ScanWorkers.MAX, ::backgroundThread).asCoroutineDispatcher().use { threads ->
                runner.run(
                    { isStopped }, BUDGET_MS, workers = { ScanWorkers.count(load.now()) }, workerContext = threads,
                    onActive = library::active, onFinished = library::finished,
                )
            }
            // JobScheduler ends a job after about ten minutes: finish early and come back for the rest.
            goesOn = outcome == LoudnessScanRunner.Outcome.BudgetUsed
            if (goesOn) R128Scheduling.continueAfter(applicationContext, manual)
        } finally {
            library.end(goesOn)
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

package de.yurtemre.sonora.loudness

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import de.yurtemre.sonora.shared.audio.loudness.LoudnessScanRunner
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext

/**
 * Decodes songs once while the phone charges and idles and computes what is missing: the EBU R128 loudness of songs
 * without a ReplayGain tag, and the tempo (BPM) and energy of every song (D-108). Every song is stored as soon as it is
 * done, so a stop (constraints lost, app update, time budget) costs at most the song in flight; the next run continues
 * with what is still pending. Nothing is ever written to the audio files.
 */
class R128ScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val koin = GlobalContext.getOrNull() ?: return Result.success()
        val settings = koin.get<SettingsRepository>()
        val manual = inputData.getBoolean(R128Scheduling.KEY_MANUAL, false)
        if (!manual && !settings.settings.first().scanLoudness) return Result.success()
        val runner = koin.get<LoudnessScanRunner>()
        // Decoding is blocking CPU work.
        val library = koin.get<LibraryAnalysis>()
        val outcome = try {
            withContext(Dispatchers.IO) { runner.run({ isStopped }, BUDGET_MS, onSong = { library.current.value = it.title }) }
        } finally {
            library.current.value = null
        }
        // JobScheduler ends a job after about ten minutes: finish early and come back for the rest.
        if (outcome == LoudnessScanRunner.Outcome.BudgetUsed) {
            R128Scheduling.continueAfter(applicationContext, manual)
        }
        return Result.success()
    }

    private companion object {
        const val BUDGET_MS = 8 * 60 * 1000L
    }
}

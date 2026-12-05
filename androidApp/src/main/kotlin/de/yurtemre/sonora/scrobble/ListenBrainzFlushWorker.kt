package de.yurtemre.sonora.scrobble

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import de.yurtemre.sonora.shared.scrobble.FlushResult
import de.yurtemre.sonora.shared.scrobble.ListenBrainzScrobbler
import org.koin.core.context.GlobalContext
import java.util.concurrent.TimeUnit

/**
 * Sends queued ListenBrainz listens when the device is online. Retries with WorkManager's exponential backoff when
 * the server throttles or is unreachable; stops quietly when the switch is off or the token was refused.
 */
class ListenBrainzFlushWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val scrobbler = GlobalContext.getOrNull()?.get<ListenBrainzScrobbler>() ?: return Result.success()
        return when (scrobbler.flush()) {
            is FlushResult.Retry -> Result.retry()
            FlushResult.NothingToSend, is FlushResult.Sent, FlushResult.NeedsRelogin, FlushResult.Disabled -> Result.success()
        }
    }

    companion object {
        private const val UNIQUE = "listenbrainz_flush"

        /** Listens finishing within this window go out in one request. */
        private const val BATCH_WINDOW_SECONDS = 15L

        /** Queues one flush; an already pending or backing-off one is kept, so songs batch up. */
        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<ListenBrainzFlushWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(BATCH_WINDOW_SECONDS, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.KEEP, request)
        }
    }
}

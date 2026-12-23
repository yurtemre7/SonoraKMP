package de.yurtemre.sonora.lyrics

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** The background job of a lyrics download. */
interface LyricsJob {
    /** True while the job is queued but not running. */
    val waiting: Flow<Boolean>

    /** Runs the job as soon as its network is there, replacing one that is queued or running. */
    fun startNow(mobileData: Boolean)

    /** Called by the running job: runs it again after [delayMs]. */
    fun continueIn(delayMs: Long, mobileData: Boolean)

    /** Stops the job and removes its notifications. */
    fun cancel()
}

/**
 * [BatchLyricsWorker] on WorkManager (D-128, like the album lookup's job). Only ever queued by the user's Start or to
 * go on with a run that is going. WorkManager holds the network constraint: the job stops when Wi-Fi goes and runs
 * again when it is back.
 */
class WorkManagerLyricsJob(private val context: Context) : LyricsJob {
    private val work get() = WorkManager.getInstance(context)

    override val waiting: Flow<Boolean>
        get() = work.getWorkInfosForUniqueWorkFlow(UNIQUE)
            .map { infos -> infos.none { it.state == WorkInfo.State.RUNNING } && infos.any { !it.state.isFinished } }

    override fun startNow(mobileData: Boolean) {
        BatchLyricsNotifier.cancelStatus(context)
        work.enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.REPLACE, request(mobileData))
    }

    /** Appended, so the job that asks for it can still finish; the delay counts from then. */
    override fun continueIn(delayMs: Long, mobileData: Boolean) {
        work.enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.APPEND_OR_REPLACE, request(mobileData, delayMs))
    }

    override fun cancel() {
        work.cancelUniqueWork(UNIQUE)
        BatchLyricsNotifier.cancelAll(context)
    }

    companion object {
        const val UNIQUE = "lyrics_fetch"

        fun request(mobileData: Boolean, delayMs: Long = 0): OneTimeWorkRequest =
            OneTimeWorkRequestBuilder<BatchLyricsWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(if (mobileData) NetworkType.CONNECTED else NetworkType.UNMETERED)
                        .build(),
                )
                .apply {
                    // WorkManager does not allow expedited work with a delay.
                    if (delayMs > 0) setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                    else setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                }
                .build()
    }
}

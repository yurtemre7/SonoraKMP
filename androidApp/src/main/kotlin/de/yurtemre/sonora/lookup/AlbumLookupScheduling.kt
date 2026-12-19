package de.yurtemre.sonora.lookup

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Scheduling of [AlbumLookupWorker] (D-118). Only ever enqueued by the owner's Start (or a change of the mobile data
 * switch while a run is going): no schedule, no trigger after a scan. WorkManager holds the network constraint, so a
 * run pauses when Wi-Fi goes and continues when it is back.
 */
object AlbumLookupScheduling {
    const val UNIQUE = "album_lookup"

    /** Unmetered (Wi-Fi) by default; any connection when the owner allowed mobile data. No charging requirement. */
    fun networkType(mobileData: Boolean): NetworkType = if (mobileData) NetworkType.CONNECTED else NetworkType.UNMETERED

    /** Starts or restarts the run's job; the run itself is persisted, so a replaced job continues at its cursor. */
    fun enqueue(context: Context, mobileData: Boolean) {
        val request = OneTimeWorkRequestBuilder<AlbumLookupWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(networkType(mobileData)).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            // A paused or throttling host (or no answer) retries later, waiting longer each time.
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE)
    }
}

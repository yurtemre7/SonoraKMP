package de.yurtemre.sonora.loudness

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf

/** What the background work (song analysis, loudness) needs from the device before it may run. */
data class ScanRequirements(
    val charging: Boolean,
    val deviceIdle: Boolean,
    val batteryNotLow: Boolean,
    val storageNotLow: Boolean,
)

/** Scheduling of [R128ScanWorker]; the policy is in [requirements], the rest is WorkManager plumbing. */
object R128Scheduling {
    const val UNIQUE = "r128_scan"

    /** Input of [R128ScanWorker]: started by "Analyse now". Also the tag of such a job, for [LibraryAnalysis]. */
    const val KEY_MANUAL = "manual"
    private const val TAG_AUTOMATIC = "r128_scan_automatic"

    /**
     * Both decode whole files, so the job waits for charging + idle + battery/storage not low. "Analyse now" is the
     * person's own choice to spend battery on it: it drops charging and idle, and only waits while the battery is low.
     * Loudness is never part of that one (D-175).
     */
    fun requirements(manual: Boolean) = ScanRequirements(
        charging = !manual, deviceIdle = !manual, batteryNotLow = true, storageNotLow = true,
    )

    internal fun ScanRequirements.toConstraints(): Constraints = Constraints.Builder()
        .setRequiresCharging(charging)
        .setRequiresDeviceIdle(deviceIdle)
        .setRequiresBatteryNotLow(batteryNotLow)
        .setRequiresStorageNotLow(storageNotLow)
        .build()

    /** No backoff criteria here: WorkManager refuses to build a job that has them and waits for idle. */
    private fun enqueue(context: Context, manual: Boolean, policy: ExistingWorkPolicy): Operation {
        val request = OneTimeWorkRequestBuilder<R128ScanWorker>()
            .setConstraints(requirements(manual).toConstraints())
            .setInputData(workDataOf(KEY_MANUAL to manual))
            .addTag(if (manual) KEY_MANUAL else TAG_AUTOMATIC)
            .build()
        return WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE, policy, request)
    }

    /** Queues the background scan; one already queued or running is kept. */
    fun schedule(context: Context) = enqueue(context, manual = false, policy = ExistingWorkPolicy.KEEP)

    /** "Analyse now": replaces the waiting job (the scan is checkpointed per song, so nothing is lost). */
    fun scanNow(context: Context) = enqueue(context, manual = true, policy = ExistingWorkPolicy.REPLACE)

    /**
     * The next run for a library that one run could not finish, under the same conditions as the one just ending. A fresh
     * job and not a retry: retries wait longer each time (up to five hours), which would end the night after a few runs.
     */
    suspend fun continueAfter(context: Context, manual: Boolean) {
        enqueue(context, manual, ExistingWorkPolicy.APPEND_OR_REPLACE).await()
    }

    /** Stops what runs; with [goOnLater] the rest waits for the charger again. */
    fun pause(context: Context, goOnLater: Boolean) {
        if (goOnLater) enqueue(context, manual = false, policy = ExistingWorkPolicy.REPLACE)
        else WorkManager.getInstance(context).cancelUniqueWork(UNIQUE)
    }

    /** Takes back what [schedule] queued. "Analyse now" is the person's own choice and goes on. */
    fun cancelAutomatic(context: Context) {
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG_AUTOMATIC)
    }
}

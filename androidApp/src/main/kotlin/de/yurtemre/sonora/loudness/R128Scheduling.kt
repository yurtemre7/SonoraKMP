package de.yurtemre.sonora.loudness

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/** What the background analysis (loudness, tempo, energy) needs from the device before it may run. */
data class ScanRequirements(
    val charging: Boolean,
    val deviceIdle: Boolean,
    val batteryNotLow: Boolean,
    val storageNotLow: Boolean,
)

/** Scheduling of [R128ScanWorker]; the policy is in [requirements], the rest is WorkManager plumbing. */
object R128Scheduling {
    const val UNIQUE = "r128_scan"

    /**
     * The analysis decodes whole files, so it waits for charging + idle + battery/storage not low. A manual
     * "Scan now" drops idle (the person is using the phone) but keeps charging, battery and storage.
     */
    fun requirements(manual: Boolean) = ScanRequirements(
        charging = true, deviceIdle = !manual, batteryNotLow = true, storageNotLow = true,
    )

    internal fun ScanRequirements.toConstraints(): Constraints = Constraints.Builder()
        .setRequiresCharging(charging)
        .setRequiresDeviceIdle(deviceIdle)
        .setRequiresBatteryNotLow(batteryNotLow)
        .setRequiresStorageNotLow(storageNotLow)
        .build()

    private fun enqueue(context: Context, manual: Boolean, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<R128ScanWorker>()
            .setConstraints(requirements(manual).toConstraints())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE, policy, request)
    }

    /** Queues the background scan; one already queued or running is kept. */
    fun schedule(context: Context) = enqueue(context, manual = false, policy = ExistingWorkPolicy.KEEP)

    /** "Analyse now": replaces the waiting job (the scan is checkpointed per song, so nothing is lost). */
    fun scanNow(context: Context) = enqueue(context, manual = true, policy = ExistingWorkPolicy.REPLACE)

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE)
    }
}

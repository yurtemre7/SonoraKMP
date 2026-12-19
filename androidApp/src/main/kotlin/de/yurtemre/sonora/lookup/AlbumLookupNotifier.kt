package de.yurtemre.sonora.lookup

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.metadata.AlbumLookupRun
import de.yurtemre.sonora.shared.metadata.BatchAlbumLookup
import de.yurtemre.sonora.ui.format.withAppLocale

/**
 * Notifications of the batch album lookup: the foreground progress while the job works (with Stop), "waiting for
 * Wi-Fi" while WorkManager holds the job for its network, and a short note when it finished. Its own low-importance
 * channel; one notification id, so each state replaces the last.
 */
object AlbumLookupNotifier {
    const val CHANNEL_ID = "album_lookup"
    const val NOTIFICATION_ID = 8893

    fun foregroundInfo(context: Context, run: AlbumLookupRun?): ForegroundInfo {
        val n = progress(context, run)
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, n)
        }
    }

    private fun progress(context: Context, run: AlbumLookupRun?): Notification {
        val ctx = context.withAppLocale()
        val b = base(context, ongoing = true)
            .setContentTitle(ctx.getString(R.string.album_batch_running))
            .addAction(0, ctx.getString(R.string.album_batch_stop), stopIntent(context))
        if (run != null && run.total > 0) {
            b.setContentText(ctx.getString(R.string.album_batch_notif_progress, run.done, run.total))
            b.setSubText(ctx.getString(R.string.album_batch_progress, run.done, run.total, BatchAlbumLookup.minutesLeft(run.remaining)))
            b.setProgress(run.total, run.done, false)
        } else {
            b.setProgress(0, 0, true)
        }
        return b.build()
    }

    /** The same progress as a plain notification, when the job could not go into the foreground. */
    fun showProgress(context: Context, run: AlbumLookupRun) = notify(context, progress(context, run))

    fun showWaiting(context: Context, mobileData: Boolean) {
        val ctx = context.withAppLocale()
        notify(
            context,
            base(context, ongoing = true)
                .setContentTitle(ctx.getString(R.string.album_batch_running))
                .setContentText(ctx.getString(if (mobileData) R.string.album_batch_waiting_network else R.string.album_batch_waiting_wifi))
                .addAction(0, ctx.getString(R.string.album_batch_stop), stopIntent(context))
                .build(),
        )
    }

    fun showFinished(context: Context, openReviews: Int) {
        val ctx = context.withAppLocale()
        val b = base(context, ongoing = false)
            .setContentTitle(ctx.getString(R.string.album_batch_notif_finished))
            .setAutoCancel(true)
        if (openReviews > 0) {
            b.setContentText(ctx.resources.getQuantityString(R.plurals.album_batch_notif_review, openReviews, openReviews))
        }
        notify(context, b.build())
    }

    fun cancel(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    private fun base(context: Context, ongoing: Boolean): NotificationCompat.Builder {
        ensureChannel(context)
        val b = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { launch ->
            b.setContentIntent(PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
        return b
    }

    private fun stopIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, AlbumLookupStopReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun notify(context: Context, notification: Notification) {
        val allowed = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!allowed) return
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ctx = context.withAppLocale()
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, ctx.getString(R.string.album_batch_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
                description = ctx.getString(R.string.album_batch_channel_description)
                setShowBadge(false)
            },
        )
    }
}

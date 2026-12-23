package de.yurtemre.sonora.lyrics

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
import de.yurtemre.sonora.ui.format.withAppLocale

/**
 * Notifications of the lyrics download, on their own low-importance channel: progress while the job works, and a status
 * (waiting for Wi-Fi, paused, ended) while it does not. Two ids, because WorkManager removes the foreground
 * notification by its id when a job ends, which would take a status posted under the same id with it.
 */
object BatchLyricsNotifier {
    private const val CHANNEL_ID = "lyrics_fetch"
    private const val PROGRESS_ID = 8898
    private const val STATUS_ID = 8899

    fun foregroundInfo(context: Context, run: LyricsRun?): ForegroundInfo {
        val n = progress(context, run)
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(PROGRESS_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(PROGRESS_ID, n)
        }
    }

    private fun progress(context: Context, run: LyricsRun?): Notification {
        val ctx = context.withAppLocale()
        val b = base(context, ongoing = true)
            .setContentTitle(ctx.getString(R.string.batch_lyrics_fetching_title))
            .addAction(0, ctx.getString(R.string.batch_lyrics_stop), action(context, BatchLyricsActionReceiver.STOP))
        if (run != null && run.total > 0) {
            b.setContentText(BatchLyricsText.progress(ctx.resources, run)).setProgress(run.total, run.position, false)
        } else {
            b.setProgress(0, 0, true)
        }
        return b.build()
    }

    /** The same progress as a plain notification, when the job could not go into the foreground. */
    fun showProgress(context: Context, run: LyricsRun) = notify(context, PROGRESS_ID, progress(context, run))

    fun showWaiting(context: Context, run: LyricsRun) {
        val ctx = context.withAppLocale()
        notify(
            context, STATUS_ID,
            base(context, ongoing = true)
                .setContentTitle(BatchLyricsText.waiting(ctx.resources, run))
                .setContentText(BatchLyricsText.progress(ctx.resources, run))
                .addAction(0, ctx.getString(R.string.batch_lyrics_stop), action(context, BatchLyricsActionReceiver.STOP))
                .build(),
        )
    }

    fun showPaused(context: Context, run: LyricsRun) {
        val ctx = context.withAppLocale()
        val text = BatchLyricsText.paused(ctx, run)
        notify(
            context, STATUS_ID,
            base(context, ongoing = true)
                .setContentTitle(ctx.getString(R.string.batch_lyrics_paused_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .addAction(0, ctx.getString(R.string.lyrics_try_now), action(context, BatchLyricsActionReceiver.TRY_NOW))
                .addAction(0, ctx.getString(R.string.batch_lyrics_stop), action(context, BatchLyricsActionReceiver.STOP))
                .build(),
        )
    }

    fun showEnded(context: Context, run: LyricsRun) {
        val ctx = context.withAppLocale()
        val text = BatchLyricsText.summary(ctx.resources, run)
        notify(
            context, STATUS_ID,
            base(context, ongoing = false)
                .setContentTitle(ctx.getString(if (run.end == LyricsRunEnd.Finished) R.string.batch_lyrics_notif_finished else R.string.batch_lyrics_notif_stopped))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .build(),
        )
    }

    fun cancelProgress(context: Context) = NotificationManagerCompat.from(context).cancel(PROGRESS_ID)

    fun cancelStatus(context: Context) = NotificationManagerCompat.from(context).cancel(STATUS_ID)

    fun cancelAll(context: Context) {
        cancelProgress(context)
        cancelStatus(context)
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

    private fun action(context: Context, name: String): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, BatchLyricsActionReceiver::class.java).setAction(name),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun notify(context: Context, id: Int, notification: Notification) {
        val allowed = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!allowed) return
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ctx = context.withAppLocale()
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, ctx.getString(R.string.batch_lyrics_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
                description = ctx.getString(R.string.batch_lyrics_channel_description)
                setShowBadge(false)
            },
        )
    }
}

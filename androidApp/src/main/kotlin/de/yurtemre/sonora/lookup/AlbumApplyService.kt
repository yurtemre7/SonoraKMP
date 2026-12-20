package de.yurtemre.sonora.lookup

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.format.withAppLocale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * Keeps a batch apply of the review list (D-118) in a foreground process while it writes, so the system does not kill
 * it between files: foreground type `dataSync`, a progress notification with Cancel (stops after the current album)
 * and a partial wake lock. Follows [AlbumBatchApplier.state] and stops itself once the batch is no longer writing.
 */
class AlbumApplyService : Service() {
    private val applier: AlbumBatchApplier by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observer: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastStartId = 0
    private var timedOut = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_CANCEL) applier.cancel()
        // Always enter the foreground first: after startForegroundService, stopping without it crashes the app.
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, build(applier.state.value),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
            )
        } catch (_: Exception) {
            // Not allowed right now: the batch still runs while the process lives.
        }
        if (observer == null) observer = scope.launch { applier.state.collect(::onState) }
        else if (applier.state.value !is BatchApplyState.Writing) stop()
        return START_NOT_STICKY
    }

    /**
     * API 35+: the daily dataSync time is used up. The system wants the foreground left at once, so the service stops
     * now; the batch itself stops after the current album (its file writes are journaled, D-118).
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        timedOut = true
        applier.cancel()
        stop()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    private fun onState(state: BatchApplyState) {
        if (state !is BatchApplyState.Writing || timedOut) { stop(); return }
        if (wakeLock == null) {
            wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SonoraKMP:albumApply").apply {
                    setReferenceCounted(false)
                    acquire(MAX_LOCK_MS)
                }
        }
        try { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, build(state)) } catch (_: SecurityException) {}
    }

    private fun stop() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelfResult(lastStartId)
    }

    private fun build(state: BatchApplyState): Notification {
        val ctx = withAppLocale()
        AlbumLookupNotifier.ensureChannel(this)
        val b = NotificationCompat.Builder(this, AlbumLookupNotifier.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentTitle(ctx.getString(R.string.batch_tag_title_writing))
        packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
            b.setContentIntent(PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
        if (state is BatchApplyState.Writing) {
            b.setContentText(ctx.getString(R.string.album_batch_writing_album, state.album, (state.albumsDone + 1).coerceAtMost(state.albumsTotal), state.albumsTotal))
            if (state.filesTotal > 0) b.setProgress(state.filesTotal, state.filesDone, false) else b.setProgress(0, 0, true)
            if (state.cancelling) b.setSubText(ctx.getString(R.string.album_batch_cancelling))
            else b.addAction(0, ctx.getString(R.string.tag_edit_cancel), cancelIntent())
        }
        return b.build()
    }

    private fun cancelIntent(): PendingIntent = PendingIntent.getService(
        this, 1, Intent(this, AlbumApplyService::class.java).setAction(ACTION_CANCEL),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private const val NOTIFICATION_ID = 8894
        private const val ACTION_CANCEL = "de.yurtemre.sonora.lookup.APPLY_CANCEL"
        private const val MAX_LOCK_MS = 60 * 60 * 1000L

        /** Called by the applier when a batch starts (the owner just tapped confirm, so the app is in the foreground). */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, AlbumApplyService::class.java))
            } catch (_: Exception) {
                // Refused (e.g. background start): the batch runs on without the foreground guard.
            }
        }
    }
}

package de.yurtemre.sonora.lookup

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.metadata.AlbumLookupRun
import de.yurtemre.sonora.shared.metadata.AlbumReviewStore
import de.yurtemre.sonora.shared.metadata.BatchAlbumLookup
import de.yurtemre.sonora.shared.metadata.RunEnd
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.net.allowsOnline
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext

/**
 * Runs the batch album lookup the owner started (D-118), in the foreground with a progress notification. The run is
 * persisted after every album, so whatever stops the job (Wi-Fi lost, the process killed, Stop) costs at most the
 * album in flight; WorkManager starts it again when its network is back and it continues at the stored cursor. The
 * job never starts a run by itself: without an active stored run it does nothing.
 */
class AlbumLookupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val store = GlobalContext.getOrNull()?.getOrNull<AlbumReviewStore>()
        return AlbumLookupNotifier.foregroundInfo(applicationContext, store?.run())
    }

    override suspend fun doWork(): Result {
        val koin = GlobalContext.getOrNull() ?: return Result.success()
        val store = koin.get<AlbumReviewStore>()
        val controller = koin.get<AlbumLookupController>()
        val settings = koin.get<SettingsRepository>()
        val start = store.run()?.takeIf { it.active } ?: return Result.success()
        val ctx = applicationContext
        val mobileData = settings.settings.first().albumLookupMobileData
        // A switch turned off while the job waited ends the run, so it never resumes by itself when it comes back on.
        if (endIfGateOff(settings, store, controller, start)) return Result.success()
        val inForeground = foreground(start)
        try {
            val songs = koin.get<LibraryRepository>().songs.first()
            val albums = AlbumGrouper.build(songs).associateBy { it.key() }
            val end = withContext(Dispatchers.IO) {
                koin.get<BatchAlbumLookup>().run(start, albums, shouldStop = { isStopped }) { s ->
                    controller.publish(s)
                    if (s.active && s.id == start.id) showProgress(s, inForeground)
                }
            }
            controller.publish(end)
            // Stopped, or replaced by a newer Start: that run's own job takes over.
            if (end.id != start.id) return Result.success()
            if (end.active) {
                // Host paused, throttling or no network (or the job is being stopped): the cursor stayed on the album.
                if (!isStopped && endIfGateOff(settings, store, controller, end)) return Result.success()
                AlbumLookupNotifier.showWaiting(ctx, mobileData)
                return Result.retry()
            }
            AlbumLookupNotifier.cancel(ctx)
            if (end.end != RunEnd.Stopped) AlbumLookupNotifier.showFinished(ctx, store.all().count { it.open })
            return Result.success()
        } catch (e: CancellationException) {
            // Stopped by WorkManager (network lost, time limit): it runs again once the constraint holds.
            if (store.run()?.let { it.active && it.id == start.id } == true) AlbumLookupNotifier.showWaiting(ctx, mobileData)
            throw e
        } catch (_: Exception) {
            // Such as a full disk: the run is still stored and active, so try again later instead of leaving it stuck.
            controller.publish(store.run())
            AlbumLookupNotifier.showWaiting(ctx, mobileData)
            return Result.retry()
        }
    }

    private suspend fun endIfGateOff(
        settings: SettingsRepository,
        store: AlbumReviewStore,
        controller: AlbumLookupController,
        run: AlbumLookupRun,
    ): Boolean {
        if (settings.settings.first().allowsOnline(OnlineFeature.MetadataLookup)) return false
        store.saveRunIfCurrent(run.copy(end = RunEnd.Disabled))
        controller.publish(store.run())
        AlbumLookupNotifier.cancel(applicationContext)
        return true
    }

    /** False when a foreground service may not start now (API 31+ from the background): it then runs as normal work. */
    private suspend fun foreground(run: AlbumLookupRun): Boolean = try {
        setForeground(AlbumLookupNotifier.foregroundInfo(applicationContext, run))
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        false
    }

    private fun showProgress(run: AlbumLookupRun, inForeground: Boolean) {
        if (inForeground) {
            try {
                setForegroundAsync(AlbumLookupNotifier.foregroundInfo(applicationContext, run))
            } catch (_: Throwable) {
            }
        } else {
            AlbumLookupNotifier.showProgress(applicationContext, run)
        }
    }
}

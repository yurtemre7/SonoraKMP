package de.yurtemre.sonora.lyrics

import android.content.Context
import android.os.SystemClock
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import org.koin.core.context.GlobalContext

/**
 * Works through the lyrics download the user started (D-128), in the foreground with a progress notification. The run
 * is saved after every song, so whatever stops the job (Wi-Fi lost, the process killed, a time limit) costs at most the
 * song in flight. Without an active stored run it does nothing.
 */
class BatchLyricsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun getForegroundInfo(): ForegroundInfo =
        BatchLyricsNotifier.foregroundInfo(applicationContext, GlobalContext.getOrNull()?.getOrNull<LyricsRunStore>()?.run())

    override suspend fun doWork(): Result {
        val koin = GlobalContext.getOrNull() ?: return Result.success()
        val runs = koin.get<LyricsRunStore>()
        val controller = koin.get<BatchLyricsController>()
        val start = runs.run()?.takeIf { it.active } ?: return Result.success()
        val ctx = applicationContext
        BatchLyricsNotifier.cancelStatus(ctx)
        val inForeground = foreground(start)
        try {
            val songs = koin.get<LibraryRepository>().songs.first().associateBy { it.id }
            var notifiedAt = 0L
            val run = koin.get<BatchLyricsFetcher>().run(
                start.id, songs,
                onSong = { controller.publish(it.title) },
                onProgress = { run ->
                    controller.publish(controller.currentTitle.value)
                    // Answers from the cache come many a second; the system drops notification updates beyond a few.
                    val now = SystemClock.elapsedRealtime()
                    if (now - notifiedAt >= NOTIFY_EVERY_MS) {
                        notifiedAt = now
                        showProgress(run, inForeground)
                    }
                },
            )
            controller.publish()
            // Null: stopped, or replaced by a newer run whose own job takes over.
            if (run == null) return Result.success()
            if (run.active) {
                controller.continueAfterPause(run)
                BatchLyricsNotifier.showPaused(ctx, run)
            } else {
                BatchLyricsNotifier.showEnded(ctx, run)
            }
            return Result.success()
        } catch (e: CancellationException) {
            // Stopped by WorkManager (network lost, time limit): it runs again once the constraint holds.
            controller.publish()
            runs.run()?.takeIf { it.active && it.id == start.id }?.let { BatchLyricsNotifier.showWaiting(ctx, it) }
            throw e
        } catch (_: Exception) {
            // Such as a full disk: the run is still stored, so try again later.
            controller.publish()
            return Result.retry()
        } finally {
            if (!inForeground) BatchLyricsNotifier.cancelProgress(ctx)
        }
    }

    /** False when a foreground service may not start now (API 31+ from the background): it then runs as normal work. */
    private suspend fun foreground(run: LyricsRun): Boolean = try {
        setForeground(BatchLyricsNotifier.foregroundInfo(applicationContext, run))
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        false
    }

    private fun showProgress(run: LyricsRun, inForeground: Boolean) {
        if (!inForeground) return BatchLyricsNotifier.showProgress(applicationContext, run)
        try {
            setForegroundAsync(BatchLyricsNotifier.foregroundInfo(applicationContext, run))
        } catch (_: Throwable) {
        }
    }

    private companion object {
        const val NOTIFY_EVERY_MS = 1_000L
    }
}

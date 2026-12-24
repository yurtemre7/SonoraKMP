package de.yurtemre.sonora.lookup

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import de.yurtemre.sonora.shared.metadata.AlbumLookupRun
import de.yurtemre.sonora.shared.metadata.AlbumReview
import de.yurtemre.sonora.shared.metadata.AlbumReviewStore
import de.yurtemre.sonora.shared.metadata.CoverImage
import de.yurtemre.sonora.shared.metadata.MusicBrainzClient
import de.yurtemre.sonora.shared.metadata.ReviewStatus
import de.yurtemre.sonora.shared.metadata.RunEnd
import de.yurtemre.sonora.shared.metadata.chooseCover
import de.yurtemre.sonora.shared.metadata.setStatus
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * The batch album lookup's app side (D-118): starts and stops the run the owner asked for, and holds the live run and
 * review list for the screens (the worker publishes each saved step here, like `BatchLyricsController`'s). The
 * source of truth is the [AlbumReviewStore]; these flows only mirror it.
 */
class AlbumLookupController(
    private val context: Context,
    private val store: AlbumReviewStore,
    private val settings: SettingsRepository,
    private val client: MusicBrainzClient,
) {
    /** App-level scope: a write the owner confirmed is recorded even if the screen that asked has gone. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _run = MutableStateFlow(store.run())
    val run: StateFlow<AlbumLookupRun?> = _run.asStateFlow()

    private val _reviews = MutableStateFlow(store.all())
    val reviews: StateFlow<List<AlbumReview>> = _reviews.asStateFlow()

    /** True while an active run's job is queued but not running: WorkManager waits for Wi-Fi (or any network). */
    val waiting: Flow<Boolean> = WorkManager.getInstance(context)
        .getWorkInfosForUniqueWorkFlow(AlbumLookupScheduling.UNIQUE)
        .map { infos -> infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED } }

    fun publish(run: AlbumLookupRun?) {
        _run.value = run
        _reviews.value = store.all()
    }

    private fun refreshReviews() {
        _reviews.value = store.all()
    }

    /** Starts a run over [queue] (album keys); ignored while one is going. */
    suspend fun start(queue: List<String>) = withContext(Dispatchers.IO) {
        if (store.run()?.active == true || queue.isEmpty()) return@withContext
        val run = AlbumLookupRun(queue, id = UUID.randomUUID().toString())
        store.saveRun(run)
        publish(run)
        client.resume() // started by a tap: an earlier failure does not hold it up
        AlbumLookupScheduling.enqueue(context, settings.settings.first().albumLookupMobileData)
    }

    /** Stop: the run is marked stopped first (a stop always wins over the worker's next save), then the job goes. */
    suspend fun stop() = withContext(Dispatchers.IO) {
        store.run()?.takeIf { it.active }?.let { store.saveRun(it.copy(end = RunEnd.Stopped)) }
        AlbumLookupScheduling.cancel(context)
        AlbumLookupNotifier.cancel(context)
        publish(store.run())
    }

    /** Hides the last run's summary. */
    suspend fun dismissSummary() = withContext(Dispatchers.IO) {
        if (store.run()?.active == false) store.saveRun(null)
        publish(store.run())
    }

    /** The switch applies to a running job at once: it is replaced with the new network constraint. */
    suspend fun setMobileData(allowed: Boolean) = withContext(Dispatchers.IO) {
        settings.setAlbumLookupMobileData(allowed)
        if (store.run()?.active == true) AlbumLookupScheduling.enqueue(context, allowed)
    }

    suspend fun skip(key: String) = withContext(Dispatchers.IO) {
        store.setStatus(key, ReviewStatus.Skipped)
        refreshReviews()
    }

    /** *Skip N selected*: dismisses several rows at once. */
    suspend fun skipAll(keys: Collection<String>) = withContext(Dispatchers.IO) {
        keys.forEach { store.setStatus(it, ReviewStatus.Skipped) }
        refreshReviews()
    }

    /** *Choose cover*: the picked front cover and its preview are kept with the row; nothing is written to files. */
    suspend fun chooseCover(key: String, cover: CoverImage, thumb: ByteArray) = withContext(Dispatchers.IO) {
        store.chooseCover(key, cover, thumb)
        refreshReviews()
    }

    /** Called only after the batch tag sheet wrote the album successfully (see `BatchAlbumLookup.applied`). */
    fun markApplied(key: String) {
        scope.launch {
            store.setStatus(key, ReviewStatus.Applied)
            refreshReviews()
        }
    }

    /** *Look up again*: forgets the stored result and looks the album up in a new run (only while none is going). */
    suspend fun lookUpAgain(key: String) = withContext(Dispatchers.IO) {
        if (store.run()?.active == true) return@withContext
        store.remove(key)
        refreshReviews()
        start(listOf(key))
    }

    fun thumb(key: String): ByteArray? = store.thumb(key)
}

package de.yurtemre.sonora.lyrics

import de.yurtemre.sonora.shared.lyrics.LrclibClient
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Starts, stops and continues the lyrics download the user asked for (D-128), and mirrors the stored run for the
 * screens. The [LyricsRunStore] is the source of truth; [BatchLyricsWorker] does the work and publishes here.
 */
class BatchLyricsController(
    private val fetcher: BatchLyricsFetcher,
    private val runs: LyricsRunStore,
    private val lrclib: LrclibClient,
    private val job: LyricsJob,
    private val clock: Clock,
) {
    private val _run = MutableStateFlow(runs.run())
    val run: StateFlow<LyricsRun?> = _run.asStateFlow()

    private val _currentTitle = MutableStateFlow<String?>(null)
    /** Title of the song being looked up; null when none is. */
    val currentTitle: StateFlow<String?> = _currentTitle.asStateFlow()

    /** True while the run's job waits for its network (or for the end of a pause). */
    val waiting: Flow<Boolean> get() = job.waiting

    suspend fun missingCount(songs: List<Song>): Int = fetcher.missing(songs).size

    /** Shows the stored run. */
    fun publish(currentTitle: String? = null) {
        _run.value = runs.run()
        _currentTitle.value = currentTitle
    }

    /** Starts a run over the songs of [songs] without lyrics; ignored while one is going. */
    suspend fun start(songs: List<Song>) = withContext(Dispatchers.IO) {
        val missing = fetcher.missing(songs)
        if (missing.isEmpty()) return@withContext
        val run = LyricsRun(id = UUID.randomUUID().toString(), total = missing.size)
        if (runs.start(run, missing.map { it.id })) job.startNow(run.mobileData)
        publish()
    }

    /** The run is marked stopped first, so a stop always wins over the job's next save. */
    suspend fun stop() = withContext(Dispatchers.IO) {
        runs.update { it.copy(end = LyricsRunEnd.Stopped, pausedUntilMs = null) }
        job.cancel()
        publish()
    }

    /** *Try now*: ends the pause and goes on with the song it stopped at. */
    suspend fun tryNow() = withContext(Dispatchers.IO) {
        val run = runs.update { it.copy(pausedUntilMs = null) } ?: return@withContext
        lrclib.resume()
        job.startNow(run.mobileData)
        publish()
    }

    /** Lets the going run use mobile data; the next run waits for Wi-Fi again. */
    suspend fun useMobileData() = withContext(Dispatchers.IO) {
        val run = runs.update { it.copy(mobileData = true) } ?: return@withContext
        job.startNow(run.mobileData)
        publish()
    }

    /** Called by the job when LRCLIB was unavailable: [run] goes on by itself when the pause is over. */
    fun continueAfterPause(run: LyricsRun) {
        val until = run.pausedUntilMs ?: return
        job.continueIn((until - clock.nowMs()).coerceAtLeast(0) + PAUSE_MARGIN_MS, run.mobileData)
        publish()
    }

    /** The data wipe: stops the job and forgets the run. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        runs.clear()
        job.cancel()
        publish()
    }

    private companion object {
        /** So the job never starts a moment before the pause is over. */
        const val PAUSE_MARGIN_MS = 1_000L
    }
}

package de.yurtemre.sonora.lyrics

import de.yurtemre.sonora.shared.lyrics.LrclibClient
import de.yurtemre.sonora.shared.lyrics.LrclibResult
import de.yurtemre.sonora.shared.lyrics.LyricsQuality
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.scan.FetchedLyricsStore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext

data class BatchLyricsProgress(
    val running: Boolean = false,
    val total: Int = 0,
    val done: Int = 0,
    val found: Int = 0,
    val notFound: Int = 0,
    val failed: Int = 0,
    val currentTitle: String? = null,
    val cancelled: Boolean = false,
    val finished: Boolean = false,
)

/**
 * Fetches missing lyrics from LRCLIB via [LrclibClient] (up to [concurrency] songs in parallel, default 10)
 * and persists hits into [FetchedLyricsStore].
 * Runs in its own [CoroutineScope] so an active batch continues even if the user navigates away from Settings.
 */
class BatchLyricsFetcher(
    private val client: LrclibClient,
    private val store: FetchedLyricsStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val concurrency: Int = DEFAULT_CONCURRENCY,
    private val onLyricsSaved: suspend (Song) -> Unit = {},
    /** Songs whose lyrics the user removed: skipped, or a bad fetched copy would come straight back. */
    private val hiddenPaths: () -> Set<String> = { emptySet() },
) {
    private val scope = CoroutineScope(SupervisorJob() + io)
    private val _progress = MutableStateFlow(BatchLyricsProgress())
    val progress: StateFlow<BatchLyricsProgress> = _progress.asStateFlow()

    private var activeJob: Job? = null

    private fun isMissing(song: Song, hidden: Set<String>): Boolean =
        song.id > 0L && !song.hasLyrics && song.filePath !in hidden && song.title.isNotBlank() && song.artist.isNotBlank() && !store.has(song.filePath)

    suspend fun missingCount(songs: List<Song>): Int = withContext(io) {
        val hidden = hiddenPaths()
        songs.count { isMissing(it, hidden) }
    }

    @Synchronized
    fun start(songs: List<Song>) {
        if (activeJob?.isActive == true || _progress.value.running) return
        _progress.value = BatchLyricsProgress(running = true)
        activeJob = scope.launch {
            val stateLock = Any()
            var done = 0
            var found = 0
            var notFound = 0
            var failed = 0
            val inFlightTitles = LinkedHashMap<Long, String>()
            val disabled = AtomicBoolean(false)
            try {
                val hidden = hiddenPaths()
                val missing = songs.filter { isMissing(it, hidden) }
                if (missing.isEmpty()) {
                    _progress.value = BatchLyricsProgress(running = false, finished = true)
                    return@launch
                }

                _progress.value = BatchLyricsProgress(
                    running = true,
                    total = missing.size,
                    currentTitle = missing.first().title,
                )

                val nextIndex = AtomicInteger(0)
                val workerCount = minOf(concurrency.coerceAtLeast(1), missing.size)

                supervisorScope {
                    val parentJob = coroutineContext[Job]
                    repeat(workerCount) {
                        launch {
                            val myJob = coroutineContext[Job]
                            while (!disabled.get()) {
                                val idx = nextIndex.getAndIncrement()
                                if (idx >= missing.size) break
                                val song = missing[idx]
                                synchronized(stateLock) {
                                    inFlightTitles[song.id] = song.title
                                    _progress.update { p ->
                                        if (p.running) p.copy(currentTitle = inFlightTitles.values.firstOrNull() ?: song.title) else p
                                    }
                                }
                                val durationSec = ((song.durationMs + 500) / 1000).toInt()
                                var songFound = false
                                var songNotFound = false
                                var songFailed = false
                                var songDisabled = false
                                try {
                                    when (val result = client.find(song.title, song.artist, song.album, durationSec)) {
                                        is LrclibResult.Found -> if (LyricsQuality.isPlaceholderText(result.text)) {
                                            songNotFound = true // an "instrumental" note is not lyrics
                                        } else {
                                            store.save(song.filePath, result.text)
                                            onLyricsSaved(song)
                                            songFound = true
                                        }
                                        LrclibResult.NotFound -> songNotFound = true
                                        LrclibResult.Failed -> songFailed = true
                                        LrclibResult.Disabled -> songDisabled = true
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Throwable) {
                                    songFailed = true
                                }
                                if (songDisabled) {
                                    if (disabled.compareAndSet(false, true)) {
                                        parentJob?.children?.forEach { child ->
                                            if (child !== myJob) child.cancel()
                                        }
                                    }
                                    break
                                }
                                if (disabled.get()) break
                                synchronized(stateLock) {
                                    inFlightTitles.remove(song.id)
                                    if (songFound) found++
                                    if (songNotFound) notFound++
                                    if (songFailed) failed++
                                    done++
                                    if (!disabled.get()) {
                                        _progress.value = BatchLyricsProgress(
                                            running = true,
                                            total = missing.size,
                                            done = done,
                                            found = found,
                                            notFound = notFound,
                                            failed = failed,
                                            currentTitle = inFlightTitles.values.firstOrNull() ?: song.title,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                synchronized(stateLock) {
                    inFlightTitles.clear()
                    if (disabled.get()) {
                        _progress.value = BatchLyricsProgress(
                            running = false,
                            total = missing.size,
                            done = done,
                            found = found,
                            notFound = notFound,
                            failed = failed,
                            currentTitle = null,
                            cancelled = true,
                            finished = false,
                        )
                    } else {
                        _progress.value = BatchLyricsProgress(
                            running = false,
                            total = missing.size,
                            done = done,
                            found = found,
                            notFound = notFound,
                            failed = failed,
                            currentTitle = null,
                            cancelled = false,
                            finished = true,
                        )
                    }
                }
            } catch (e: CancellationException) {
                synchronized(stateLock) {
                    inFlightTitles.clear()
                    _progress.value = BatchLyricsProgress(
                        running = false,
                        total = _progress.value.total,
                        done = done,
                        found = found,
                        notFound = notFound,
                        failed = failed,
                        currentTitle = null,
                        cancelled = true,
                        finished = false,
                    )
                }
                throw e
            } finally {
                _progress.update { if (it.running) it.copy(running = false, currentTitle = null) else it }
            }
        }
    }

    @Synchronized
    fun cancel() {
        val job = activeJob
        activeJob = null
        job?.cancel()
        _progress.update {
            if (it.running) it.copy(running = false, cancelled = true, currentTitle = null) else it
        }
    }

    fun dismissSummary() {
        _progress.update {
            if (!it.running && (it.finished || it.cancelled)) BatchLyricsProgress() else it
        }
    }

    companion object {
        const val DEFAULT_CONCURRENCY = 10
    }
}

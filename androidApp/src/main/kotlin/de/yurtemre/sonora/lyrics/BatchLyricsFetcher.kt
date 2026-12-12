package de.yurtemre.sonora.lyrics

import de.yurtemre.sonora.shared.lyrics.LrclibClient
import de.yurtemre.sonora.shared.lyrics.LrclibResult
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.scan.FetchedLyricsStore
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
 * Fetches missing lyrics sequentially from LRCLIB via [LrclibClient] and persists hits into [FetchedLyricsStore].
 * Runs in its own [CoroutineScope] so an active batch continues even if the user navigates away from Settings.
 */
class BatchLyricsFetcher(
    private val client: LrclibClient,
    private val store: FetchedLyricsStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val onLyricsSaved: suspend (Song) -> Unit = {},
) {
    private val scope = CoroutineScope(SupervisorJob() + io)
    private val _progress = MutableStateFlow(BatchLyricsProgress())
    val progress: StateFlow<BatchLyricsProgress> = _progress.asStateFlow()

    private var activeJob: Job? = null

    private fun isMissing(song: Song): Boolean =
        song.id > 0L && !song.hasLyrics && song.title.isNotBlank() && song.artist.isNotBlank() && !store.has(song.filePath)

    suspend fun missingCount(songs: List<Song>): Int = withContext(io) {
        songs.count(::isMissing)
    }

    @Synchronized
    fun start(songs: List<Song>) {
        if (activeJob?.isActive == true || _progress.value.running) return
        _progress.value = BatchLyricsProgress(running = true)
        activeJob = scope.launch {
            try {
                val missing = songs.filter(::isMissing)
                if (missing.isEmpty()) {
                    _progress.value = BatchLyricsProgress(running = false, finished = true)
                    return@launch
                }

                var done = 0
                var found = 0
                var notFound = 0
                var failed = 0

                _progress.value = BatchLyricsProgress(
                    running = true,
                    total = missing.size,
                    currentTitle = missing.first().title,
                )

                for (song in missing) {
                    _progress.update { it.copy(currentTitle = song.title) }
                    val durationSec = ((song.durationMs + 500) / 1000).toInt()
                    val disabled = try {
                        when (val result = client.find(song.title, song.artist, song.album, durationSec)) {
                            is LrclibResult.Found -> {
                                store.save(song.filePath, result.text)
                                onLyricsSaved(song)
                                found++
                                false
                            }
                            LrclibResult.NotFound -> {
                                notFound++
                                false
                            }
                            LrclibResult.Failed -> {
                                failed++
                                false
                            }
                            LrclibResult.Disabled -> true
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        failed++
                        false
                    }
                    if (disabled) {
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
                        return@launch
                    }
                    done++
                    _progress.value = BatchLyricsProgress(
                        running = true,
                        total = missing.size,
                        done = done,
                        found = found,
                        notFound = notFound,
                        failed = failed,
                        currentTitle = song.title,
                    )
                }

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
            } catch (e: CancellationException) {
                _progress.update { it.copy(running = false, cancelled = true, currentTitle = null) }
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
}

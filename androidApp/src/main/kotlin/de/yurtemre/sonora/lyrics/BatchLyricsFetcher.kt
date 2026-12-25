package de.yurtemre.sonora.lyrics

import de.yurtemre.sonora.shared.lyrics.LrclibClient
import de.yurtemre.sonora.shared.lyrics.LrclibResult
import de.yurtemre.sonora.shared.lyrics.LyricsQuality
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.scan.FetchedLyricsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Fetches missing lyrics from LRCLIB via [LrclibClient] into [FetchedLyricsStore], one song after another as LRCLIB
 * asks, and saves the run in [runs] after every song so it can go on after a pause or a killed process (D-128).
 * [BatchLyricsWorker] calls [run]; [BatchLyricsController] starts and stops it.
 */
class BatchLyricsFetcher(
    private val client: LrclibClient,
    private val store: FetchedLyricsStore,
    private val runs: LyricsRunStore,
    private val clock: Clock,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Marks songs as having lyrics, several at once: each call makes the whole library reload. */
    private val onLyricsSaved: suspend (List<Song>) -> Unit = {},
    /** Songs whose lyrics the user removed: skipped, or a bad fetched copy would come straight back. */
    private val hiddenPaths: () -> Set<String> = { emptySet() },
) {
    private enum class Outcome { Found, NotFound, Failed, Skipped }

    private fun isMissing(song: Song, hidden: Set<String>): Boolean =
        song.id > 0L && !song.hasLyrics && song.filePath !in hidden && song.title.isNotBlank() && song.artist.isNotBlank() && !store.has(song.filePath)

    suspend fun missing(songs: List<Song>): List<Song> = withContext(io) {
        val hidden = hiddenPaths()
        songs.filter { isMissing(it, hidden) }
    }

    /**
     * Works through the stored run [id] from its position; [songs] is the library by song id. Returns the ended run, or
     * a still active one with [LyricsRun.pausedUntilMs] set when LRCLIB is unavailable (the position stays on that
     * song, so nothing is skipped), or null when the run was stopped or replaced meanwhile.
     */
    suspend fun run(
        id: String,
        songs: Map<Long, Song>,
        onSong: (Song) -> Unit = {},
        onProgress: (LyricsRun) -> Unit = {},
    ): LyricsRun? = withContext(io) {
        val queue = runs.queue()
        val hidden = hiddenPaths()
        val run = runs.update(id) { it.copy(pausedUntilMs = null) } ?: return@withContext null
        val marks = Marks()
        // The process was killed before these were marked.
        queue.take(run.position).mapNotNull(songs::get)
            .filter { !it.hasLyrics && it.filePath !in hidden && store.has(it.filePath) }.forEach(marks::add)
        try {
            work(id, run, queue, hidden, songs, marks, onSong, onProgress)
        } finally {
            withContext(NonCancellable) { marks.flush() }
        }
    }

    private suspend fun work(
        id: String,
        start: LyricsRun,
        queue: List<Long>,
        hidden: Set<String>,
        songs: Map<Long, Song>,
        marks: Marks,
        onSong: (Song) -> Unit,
        onProgress: (LyricsRun) -> Unit,
    ): LyricsRun? {
        var run = start
        while (run.position < queue.size) {
            currentCoroutineContext().ensureActive()
            marks.flushIfDue()
            val position = run.position
            val song = songs[queue[position]]
            val outcome = when {
                song == null -> Outcome.Skipped
                // Saved just before the process was killed, before the run was: count it, do not fetch it again.
                !song.hasLyrics && store.has(song.filePath) -> saved(song, marks)
                !isMissing(song, hidden) -> Outcome.Skipped
                else -> {
                    onSong(song)
                    when (val r = client.find(song.title, song.artist, song.album, ((song.durationMs + 500) / 1000).toInt())) {
                        is LrclibResult.Found ->
                            // An "instrumental" note is not lyrics.
                            if (LyricsQuality.isPlaceholderText(r.text)) Outcome.NotFound else saved(song, marks, r.text)
                        LrclibResult.NotFound -> Outcome.NotFound
                        LrclibResult.Failed -> Outcome.Failed
                        is LrclibResult.Unavailable -> {
                            val until = r.untilMs ?: (clock.nowMs() + SHORT_PAUSE_MS)
                            return runs.update(id) { it.copy(pausedUntilMs = until) }
                        }
                        LrclibResult.Disabled -> return runs.update(id) { it.copy(end = LyricsRunEnd.Disabled) }
                    }
                }
            }
            run = runs.update(id) { it.after(position, outcome) } ?: return null
            if (!run.active) return run
            onProgress(run)
        }
        marks.flush() // before the run ends: one that is over does not resume, and could not mark them later
        return runs.update(id) { it.copy(end = LyricsRunEnd.Finished) }
    }

    /** Stores [text] (null: already stored) and has the song marked; a full disk fails this song only. */
    private fun saved(song: Song, marks: Marks, text: String? = null): Outcome = try {
        if (text != null) store.save(song.filePath, text)
        marks.add(song)
        Outcome.Found
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Outcome.Failed
    }

    /** Songs whose lyrics are stored but which are not marked in the library yet. */
    private inner class Marks {
        private val songs = ArrayList<Song>()
        private var sinceMs = 0L

        fun add(song: Song) {
            if (songs.isEmpty()) sinceMs = clock.nowMs()
            songs += song
        }

        suspend fun flushIfDue() {
            if (songs.size >= MARK_SONGS || songs.isNotEmpty() && clock.nowMs() - sinceMs >= MARK_MS) flush()
        }

        /** After a database error the songs stay for the next attempt; the next library scan marks them at the latest. */
        suspend fun flush() {
            if (songs.isEmpty()) return
            sinceMs = clock.nowMs()
            // The user may have removed some of these lyrics since they were found.
            val hidden = hiddenPaths()
            songs.removeAll { it.filePath in hidden || !store.has(it.filePath) }
            if (songs.isEmpty()) return
            try {
                onLyricsSaved(songs.toList())
                songs.clear()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private fun LyricsRun.after(position: Int, outcome: Outcome): LyricsRun {
        if (this.position != position) return this // another job of this run was here first
        val inARow = when (outcome) {
            Outcome.Failed -> failedInARow + 1
            Outcome.Skipped -> failedInARow
            else -> 0
        }
        return copy(
            position = position + 1,
            found = found + if (outcome == Outcome.Found) 1 else 0,
            notFound = notFound + if (outcome == Outcome.NotFound) 1 else 0,
            failed = failed + if (outcome == Outcome.Failed) 1 else 0,
            failedInARow = inARow,
            end = if (inARow >= MAX_FAILURES_IN_A_ROW) LyricsRunEnd.Failed else null,
        )
    }

    companion object {
        const val MAX_FAILURES_IN_A_ROW = 5
        private const val MARK_SONGS = 50
        private const val MARK_MS = 30_000L
        private const val SHORT_PAUSE_MS = 60_000L
    }
}

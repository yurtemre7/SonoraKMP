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
    private val onLyricsSaved: suspend (Song) -> Unit = {},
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
        var run = runs.update(id) { it.copy(pausedUntilMs = null) } ?: return@withContext null
        while (run.position < queue.size) {
            ensureActive()
            val position = run.position
            val song = songs[queue[position]]
            val outcome = when {
                song == null -> Outcome.Skipped
                // Saved just before the process was killed, before the run was: count it, do not fetch it again.
                !song.hasLyrics && store.has(song.filePath) -> saved(song)
                !isMissing(song, hidden) -> Outcome.Skipped
                else -> {
                    onSong(song)
                    when (val r = client.find(song.title, song.artist, song.album, ((song.durationMs + 500) / 1000).toInt())) {
                        is LrclibResult.Found ->
                            // An "instrumental" note is not lyrics.
                            if (LyricsQuality.isPlaceholderText(r.text)) Outcome.NotFound else saved(song, r.text)
                        LrclibResult.NotFound -> Outcome.NotFound
                        LrclibResult.Failed -> Outcome.Failed
                        is LrclibResult.Unavailable -> {
                            val until = r.untilMs ?: (clock.nowMs() + SHORT_PAUSE_MS)
                            return@withContext runs.update(id) { it.copy(pausedUntilMs = until) }
                        }
                        LrclibResult.Disabled -> return@withContext runs.update(id) { it.copy(end = LyricsRunEnd.Disabled) }
                    }
                }
            }
            run = runs.update(id) { it.after(position, outcome) } ?: return@withContext null
            if (!run.active) return@withContext run
            onProgress(run)
        }
        runs.update(id) { it.copy(end = LyricsRunEnd.Finished) }
    }

    /** Stores [text] (null: already stored) and marks the song; a full disk or a database error fails this song only. */
    private suspend fun saved(song: Song, text: String? = null): Outcome = try {
        if (text != null) store.save(song.filePath, text)
        onLyricsSaved(song)
        Outcome.Found
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Outcome.Failed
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
        private const val SHORT_PAUSE_MS = 60_000L
    }
}

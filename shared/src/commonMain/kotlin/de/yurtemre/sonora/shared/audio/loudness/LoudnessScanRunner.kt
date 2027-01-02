package de.yurtemre.sonora.shared.audio.loudness

import de.yurtemre.sonora.shared.audio.analysis.TrackAnalyzer
import de.yurtemre.sonora.shared.model.AnalysisInfo
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongShape
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.coroutineContext

/** One block of decoded audio: planar float channels in -1..1, of which the first [frames] samples are valid. */
class PcmChunk(val channels: Array<FloatArray>, val frames: Int)

/** The file cannot be read at the moment (its card is out, the phone has no decoder free): worth another try later. [noDecoder]: the phone has none left. */
class PcmUnavailableException(message: String, cause: Throwable? = null, val noDecoder: Boolean = false) : Exception(message, cause)

/** Decoded audio of one file; blocking, so call it from an IO dispatcher. [close] releases the codec. */
interface PcmStream : AutoCloseable {
    val sampleRate: Int
    val channelCount: Int

    /** Next chunk, or null at the end of the stream. Throws when the file cannot be decoded. */
    fun read(): PcmChunk?
}

/** Opens a file as float PCM (androidMain: MediaExtractor + MediaCodec). Throws when the file has no decodable audio. */
fun interface PcmDecoder {
    fun open(path: String): PcmStream
}

/** Persistence the scan needs; the DAO adapter lives next to the worker, tests use a fake. */
interface LoudnessStore {
    /** Songs whose moments, tempo and energy are missing, shortest first. */
    suspend fun pending(limit: Int): List<Song>

    /** Songs without a ReplayGain tag whose loudness was never measured, shortest first. */
    suspend fun pendingLoudness(limit: Int): List<Song> = emptyList()

    /**
     * Stores what the pass computed for [song]: [loudness] and/or [analysis], each null when it was not part of this
     * pass. False when the row no longer matches the file the scan started on.
     */
    suspend fun write(song: Song, loudness: R128Info?, analysis: AnalysisInfo?): Boolean

    /** Ids of the [songs] whose level over time was never stored, such as those analysed by an older version. */
    suspend fun withoutShape(songs: List<Song>): Set<Long> = emptySet()

    /** The stored state of [song], null when its file changed since or it is not in the library. */
    suspend fun current(song: Song): Song? = null

    /**
     * Whether hearing [song] now could give it a better shape than it has: it has none, or one of an older file or
     * version, or it could not be read the last time.
     */
    suspend fun wantsShape(song: Song): Boolean = false

    /** Stores the level over time and the moments of [song]; called after a [write] that was not refused. */
    suspend fun writeShape(song: Song, shape: SongShape) = Unit
}

/**
 * Hears pending songs, several at once. Two things can be computed, and [Task] says which (D-175): the song analysis
 * (moments, level over time, tempo and energy) and the EBU R128 loudness of songs without a ReplayGain tag. Per song only what is
 * missing runs, and a song that needs both in the same run is decoded once. Every song is written the moment it is finished (checkpoint), so
 * stopping at any point loses at most the songs in flight. Failed files are stored as state 2 and are not retried until
 * the file changes; one that is only out of reach ([PcmUnavailableException]) stays pending. A song that does not fit
 * into what is left of the run waits for the next one; one too long for a whole run is judged by what was heard.
 */
class LoudnessScanRunner(
    private val store: LoudnessStore,
    private val decoder: PcmDecoder,
    private val batchSize: Int = 20,
    private val nowMs: () -> Long = { 0L },
) {
    enum class Outcome { Done, Stopped, BudgetUsed }

    /** What a run computes. */
    enum class Task(internal val analysis: Boolean, internal val loudness: Boolean) {
        /** Somebody waits for it: nothing but the song analysis. */
        Analysis(true, false),
        /** The song analysis, and the loudness of the same songs while they are decoded anyway. */
        AnalysisWithLoudness(true, true),
        /** Only the loudness, of the songs the analysis is done with. */
        Loudness(false, true),
    }

    private class Queued(val song: Song, val noShape: Boolean)

    /**
     * Runs until nothing is pending ([Outcome.Done]), [shouldStop] turns true ([Outcome.Stopped]) or [budgetMs]
     * has passed ([Outcome.BudgetUsed], so the caller can reschedule before the platform's job limit). The decode
     * of a song in flight is abandoned on stop without writing anything.
     *
     * Up to [workers] songs are in flight at once, each on a thread of [workerContext] (D-174). A song that is done makes
     * room for the next one at once. [workers] is asked each time, and every [RESIZE_MS]: with fewer than before, the songs in
     * flight are finished and no new ones start. When the phone has no decoder left for one more, the run goes on with as
     * many as it got. [onActive] gets the songs in flight, [onFinished] each one that was heard.
     */
    @OptIn(ExperimentalCoroutinesApi::class) // onTimeout
    suspend fun run(
        shouldStop: () -> Boolean,
        task: Task = Task.Analysis,
        budgetMs: Long = Long.MAX_VALUE,
        workers: () -> Int = { 1 },
        workerContext: CoroutineContext = EmptyCoroutineContext,
        onActive: (List<Song>) -> Unit = {},
        onFinished: (Song) -> Unit = {},
        onProgress: (scanned: Int) -> Unit = {},
    ): Outcome = coroutineScope {
        val start = nowMs()
        val outOfTime = { nowMs() - start >= budgetMs }
        val ended = Channel<Pair<Queued, Attempt>>(Channel.UNLIMITED)
        val queue = ArrayDeque<Queued>()
        val active = ArrayList<Queued>()
        val attempted = HashSet<Long>()
        var decoders = Int.MAX_VALUE
        var anyEnded = false
        var scanned = 0
        var outcome: Outcome? = null
        while (true) {
            while (outcome == null && active.size < workers().coerceIn(1, decoders)) {
                if (shouldStop()) {
                    outcome = Outcome.Stopped
                    break
                }
                if (queue.isEmpty()) queue += nextBatch(task, attempted)
                val next = queue.firstOrNull() ?: break
                if (outOfTime()) {
                    outcome = Outcome.BudgetUsed
                    break
                }
                queue.removeFirst()
                attempted += next.song.id
                active += next
                val firstOfRun = !anyEnded
                launch(workerContext) {
                    val done = scanOne(next.song, next.noShape, task, shouldStop, outOfTime, firstOfRun)
                    if (done is Scanned && store.write(next.song, done.loudness, done.analysis)) done.shape?.let { store.writeShape(next.song, it) }
                    ended.send(next to done)
                }
            }
            onActive(active.map { it.song })
            if (active.isEmpty()) break
            val (song, done) = select<Pair<Queued, Attempt>?> {
                ended.onReceive { it }
                onTimeout(RESIZE_MS) { null }
            } ?: continue
            active -= song
            anyEnded = true
            when (done) {
                Attempt.Stopped -> outcome = Outcome.Stopped
                Attempt.OutOfTime -> outcome = outcome ?: Outcome.BudgetUsed
                is Attempt.NotNow -> if (done.noDecoder && active.isNotEmpty()) {
                    decoders = active.size
                    queue.addFirst(song)
                }
                is Scanned -> {
                    onFinished(song.song)
                    onProgress(++scanned)
                }
            }
        }
        outcome ?: Outcome.Done
    }

    /** The next songs that this run has not tried. Those it tried and could not store stay pending and are passed over. */
    private suspend fun nextBatch(task: Task, attempted: Set<Long>): List<Queued> {
        var limit = batchSize
        while (true) {
            val page = if (task.analysis) store.pending(limit) else store.pendingLoudness(limit)
            val batch = page.filter { it.id !in attempted }.take(batchSize)
            if (batch.isEmpty() && page.size >= limit) {
                limit *= 2
                continue
            }
            val noShape = if (task.analysis) store.withoutShape(batch) else emptySet()
            return batch.map { Queued(it, it.id in noShape) }
        }
    }

    /**
     * Hears [song] now, for its moments and waveform, tempo and energy; does nothing when they
     * are known. A song that failed before is tried again: it plays, so the file may be fine after all. Its loudness is left to [run].
     * [onStart] is called when there is something to do. True when something was stored; cancelling stops it.
     */
    suspend fun runOne(song: Song, onStart: () -> Unit = {}): Boolean {
        val now = store.current(song) ?: return false
        if (!store.wantsShape(now)) return false
        onStart()
        val done = scanOne(now, true, Task.Analysis, { false }, outOfTime = { false }, firstOfRun = true, asked = true) as? Scanned ?: return false
        val shape = done.shape ?: return false
        if (!store.write(now, null, done.analysis)) return false
        store.writeShape(now, shape)
        return true
    }

    /**
     * Hears [song] now and replaces what is known about it, whether it was analysed before or not (D-171). False when the file
     * could not be read; what was known about a song analysed before stays then.
     */
    suspend fun analyseAgain(song: Song): Boolean {
        val now = store.current(song) ?: return false
        val done = scanOne(now, true, Task.Analysis, { false }, outOfTime = { false }, firstOfRun = true, asked = true) as? Scanned ?: return false
        val shape = done.shape
        val readable = shape != null && shape.bands != null
        if (!readable && now.analysis.isDone) return false
        if (!store.write(now, null, done.analysis)) return false
        if (shape != null) store.writeShape(now, shape)
        return readable
    }

    private sealed interface Attempt {
        data object Stopped : Attempt
        data object OutOfTime : Attempt
        /** The file or a decoder is out of reach: nothing is stored, a later run tries again. */
        class NotNow(val noDecoder: Boolean) : Attempt
    }

    /** What one decode pass produced; a null part was not needed. A failed decode is stored as state 2. */
    private class Scanned(val loudness: R128Info?, val analysis: AnalysisInfo?, val shape: SongShape? = null) : Attempt

    /** [firstOfRun]: it had the whole time, alone or next to others, so another run would get no further. [asked]: for this very song, so it is tried even if it failed before. */
    private suspend fun scanOne(
        song: Song, noShape: Boolean, task: Task, shouldStop: () -> Boolean, outOfTime: () -> Boolean, firstOfRun: Boolean,
        asked: Boolean = false,
    ): Attempt {
        val sig = R128Info.fileSig(song.fileSize, song.lastModifiedMs)
        val wantLoudness = task.loudness && song.needsLoudness()
        val wantAnalysis = task.analysis && (song.analysis.state == AnalysisInfo.STATE_NEVER || asked && !song.analysis.isDone)
        // A song that is only heard again keeps its tempo and energy when that fails.
        val wantShape = wantAnalysis || noShape && song.analysis.isDone
        if (!wantLoudness && !wantShape) return Scanned(null, null)
        val stream = try {
            decoder.open(song.filePath)
        } catch (t: Throwable) {
            coroutineContext.ensureActive()
            return if (t is PcmUnavailableException) Attempt.NotNow(t.noDecoder) else failed(wantLoudness, wantAnalysis, wantShape, sig)
        }
        try {
            // A rate or channel layout the DSP does not support fails that part only.
            val meter = if (wantLoudness) {
                try { R128Meter(stream.sampleRate, stream.channelCount) } catch (_: IllegalArgumentException) { null }
            } else null
            val analyzer = if (wantShape) {
                try { TrackAnalyzer(stream.sampleRate, stream.channelCount) } catch (_: IllegalArgumentException) { null }
            } else null
            if (meter == null && analyzer == null) return failed(wantLoudness, wantAnalysis, wantShape, sig)
            var cutShort = false
            while (true) {
                coroutineContext.ensureActive()
                if (shouldStop()) return Attempt.Stopped
                if (outOfTime()) {
                    if (firstOfRun) {
                        cutShort = true
                        break
                    }
                    return Attempt.OutOfTime
                }
                val chunk: PcmChunk? = try {
                    stream.read()
                } catch (t: Throwable) {
                    coroutineContext.ensureActive()
                    return if (t is PcmUnavailableException) Attempt.NotNow(t.noDecoder) else failed(wantLoudness, wantAnalysis, wantShape, sig)
                }
                if (chunk == null) break
                meter?.process(chunk.channels, chunk.frames)
                analyzer?.process(chunk.channels, chunk.frames)
            }
            val measured = meter?.result()
            // Samples read in a format they are not in: whatever else was computed from them is as wrong.
            if (measured != null && (measured.lufs > MAX_LUFS || measured.lufs.isNaN() || !measured.samplePeak.isFinite())) {
                return failed(wantLoudness, wantAnalysis, wantShape, sig)
            }
            val loudness = when {
                !wantLoudness -> null
                measured == null -> R128Info(state = R128Info.STATE_FAILED, fileSig = sig)
                else -> {
                    val r = measured
                    // Silence or a file shorter than one block: a real result (nothing to level), never retried.
                    R128Info(
                        trackLufs = r.lufs.takeIf { it.isFinite() }, peak = r.samplePeak, blocks = r.gatedBlocks,
                        state = R128Info.STATE_DONE, fileSig = sig,
                    )
                }
            }
            val heard = analyzer?.result()
            val analysis = when {
                !wantAnalysis && (!wantShape || heard == null || cutShort) -> null
                heard == null -> AnalysisInfo(state = AnalysisInfo.STATE_FAILED)
                else -> AnalysisInfo(heard.bpm, heard.bpmConfidence, heard.energy, AnalysisInfo.STATE_DONE)
            }
            val shape = when {
                !wantShape -> null
                heard == null || cutShort -> SongShape.Unreadable // half a song says nothing about where its parts are
                else -> heard.shape
            }
            return Scanned(loudness, analysis, shape)
        } finally {
            runCatching { stream.close() }
        }
    }

    private companion object {
        /** Music at full scale all the time stays near 0 LUFS. */
        const val MAX_LUFS = 5.0

        /** How often the number of songs in flight is looked at again while none of them ends. */
        const val RESIZE_MS = 2_000L
    }

    private fun Song.needsLoudness(): Boolean =
        r128.state == R128Info.STATE_NEVER && replayGain?.trackGain == null && replayGain?.albumGain == null

    private fun failed(wantLoudness: Boolean, wantAnalysis: Boolean, wantShape: Boolean, sig: String?) = Scanned(
        if (wantLoudness) R128Info(state = R128Info.STATE_FAILED, fileSig = sig) else null,
        if (wantAnalysis) AnalysisInfo(state = AnalysisInfo.STATE_FAILED) else null,
        if (wantShape) SongShape.Unreadable else null,
    )
}

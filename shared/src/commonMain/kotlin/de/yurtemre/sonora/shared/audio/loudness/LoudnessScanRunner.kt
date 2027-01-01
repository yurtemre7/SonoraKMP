package de.yurtemre.sonora.shared.audio.loudness

import de.yurtemre.sonora.shared.audio.analysis.TrackAnalyzer
import de.yurtemre.sonora.shared.model.AnalysisInfo
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongShape
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/** One block of decoded audio: planar float channels in -1..1, of which the first [frames] samples are valid. */
class PcmChunk(val channels: Array<FloatArray>, val frames: Int)

/** The file cannot be read at the moment (its card is out, the phone has no decoder free): worth another try later. */
class PcmUnavailableException(message: String, cause: Throwable? = null) : Exception(message, cause)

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
    /** Songs with something left to compute (loudness of an untagged song; tempo, energy and shape of any), shortest first. */
    suspend fun pending(limit: Int): List<Song>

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
 * Computes EBU R128 loudness, tempo / energy and the shape (level over time, moments) for pending songs in ONE decode pass, one batch after the other.
 * Per song only the parts that are missing run: loudness for untagged songs never measured, analysis for songs never
 * analysed; a song with both missing is decoded once. Every song is written the moment it is finished (checkpoint), so
 * stopping at any point loses at most the song in flight. Failed files are stored as state 2 and are not retried until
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

    /**
     * Runs until nothing is pending ([Outcome.Done]), [shouldStop] turns true ([Outcome.Stopped]) or [budgetMs]
     * has passed ([Outcome.BudgetUsed], so the caller can reschedule before the platform's job limit). The decode
     * of the song in flight is abandoned on stop without writing anything.
     */
    suspend fun run(
        shouldStop: () -> Boolean,
        budgetMs: Long = Long.MAX_VALUE,
        onSong: (Song) -> Unit = {},
        onProgress: (scanned: Int) -> Unit = {},
    ): Outcome {
        val start = nowMs()
        val attempted = HashSet<Long>()
        var scanned = 0
        while (true) {
            if (shouldStop()) return Outcome.Stopped
            // A row whose write was refused (file changed meanwhile) stays pending; skip it so the loop ends.
            val batch = store.pending(batchSize + attempted.size).filter { it.id !in attempted }.take(batchSize)
            if (batch.isEmpty()) return Outcome.Done
            val noShape = store.withoutShape(batch)
            for (song in batch) {
                if (shouldStop()) return Outcome.Stopped
                if (nowMs() - start >= budgetMs) return Outcome.BudgetUsed
                val firstOfRun = attempted.isEmpty()
                attempted += song.id
                onSong(song)
                when (val done = scanOne(song, song.id in noShape, shouldStop, outOfTime = { nowMs() - start >= budgetMs }, firstOfRun)) {
                    Attempt.Stopped -> return Outcome.Stopped
                    Attempt.OutOfTime -> return Outcome.BudgetUsed
                    Attempt.NotNow -> Unit
                    is Scanned -> {
                        if (store.write(song, done.loudness, done.analysis)) done.shape?.let { store.writeShape(song, it) }
                        onProgress(++scanned)
                    }
                }
            }
        }
    }

    /**
     * Hears [song] now, for its moments and waveform, tempo and energy; does nothing when they
     * are known. A song that failed before is tried again: it plays, so the file may be fine after all. Its loudness is left to [run]: storing that would change the volume while it plays.
     * [onStart] is called when there is something to do. True when something was stored; cancelling stops it.
     */
    suspend fun runOne(song: Song, onStart: () -> Unit = {}): Boolean {
        val now = store.current(song) ?: return false
        if (!store.wantsShape(now)) return false
        onStart()
        val done = scanOne(now, true, { false }, outOfTime = { false }, firstOfRun = true, playing = true) as? Scanned ?: return false
        val shape = done.shape ?: return false
        if (!store.write(now, null, done.analysis)) return false
        store.writeShape(now, shape)
        return true
    }

    /**
     * Hears [song] now and replaces what is known about it, whether it was analysed before or not (D-171). Missing
     * loudness is measured only [withLoudness]: storing it changes the volume of a song that plays. False when the file
     * could not be read; what was known about a song analysed before stays then.
     */
    suspend fun analyseAgain(song: Song, withLoudness: Boolean): Boolean {
        val now = store.current(song) ?: return false
        val done = scanOne(now, true, { false }, outOfTime = { false }, firstOfRun = true, playing = true, withLoudness = withLoudness) as? Scanned ?: return false
        val shape = done.shape
        val readable = shape != null && shape.bands != null
        if (!readable && now.analysis.isDone) return false
        if (!store.write(now, done.loudness, done.analysis)) return false
        if (shape != null) store.writeShape(now, shape)
        return readable
    }

    private sealed interface Attempt {
        data object Stopped : Attempt
        data object OutOfTime : Attempt
        /** The file or a decoder is out of reach: nothing is stored, a later run tries again. */
        data object NotNow : Attempt
    }

    /** What one decode pass produced; a null part was not needed. A failed decode is stored as state 2. */
    private class Scanned(val loudness: R128Info?, val analysis: AnalysisInfo?, val shape: SongShape? = null) : Attempt

    /** [firstOfRun]: it had the whole time, so another run would get no further. */
    private suspend fun scanOne(
        song: Song, noShape: Boolean, shouldStop: () -> Boolean, outOfTime: () -> Boolean, firstOfRun: Boolean,
        playing: Boolean = false, withLoudness: Boolean = !playing,
    ): Attempt {
        val sig = R128Info.fileSig(song.fileSize, song.lastModifiedMs)
        val wantLoudness = withLoudness && song.needsLoudness()
        val wantAnalysis = song.analysis.state == AnalysisInfo.STATE_NEVER || playing && !song.analysis.isDone
        // A song that is only heard again keeps its tempo and energy when that fails.
        val wantShape = wantAnalysis || noShape && song.analysis.isDone
        if (!wantLoudness && !wantShape) return Scanned(null, null)
        val stream = try {
            decoder.open(song.filePath)
        } catch (t: Throwable) {
            coroutineContext.ensureActive()
            return if (t is PcmUnavailableException) Attempt.NotNow else failed(wantLoudness, wantAnalysis, wantShape, sig)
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
                    return if (t is PcmUnavailableException) Attempt.NotNow else failed(wantLoudness, wantAnalysis, wantShape, sig)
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
    }

    private fun Song.needsLoudness(): Boolean =
        r128.state == R128Info.STATE_NEVER && replayGain?.trackGain == null && replayGain?.albumGain == null

    private fun failed(wantLoudness: Boolean, wantAnalysis: Boolean, wantShape: Boolean, sig: String?) = Scanned(
        if (wantLoudness) R128Info(state = R128Info.STATE_FAILED, fileSig = sig) else null,
        if (wantAnalysis) AnalysisInfo(state = AnalysisInfo.STATE_FAILED) else null,
        if (wantShape) SongShape.Unreadable else null,
    )
}

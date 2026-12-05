package de.yurtemre.sonora.shared.audio.loudness

import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/** One block of decoded audio: planar float channels in -1..1, of which the first [frames] samples are valid. */
class PcmChunk(val channels: Array<FloatArray>, val frames: Int)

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
    /** Untagged songs never scanned, oldest id first. */
    suspend fun pending(limit: Int): List<Song>

    /** Stores [info] for [song]; false when the row no longer matches the file the scan started on. */
    suspend fun write(song: Song, info: R128Info): Boolean
}

/**
 * Computes EBU R128 loudness for pending songs, one batch after the other. Every song is written the moment it
 * is finished (checkpoint), so stopping at any point loses at most the song in flight. Failed files are stored as
 * state 2 and are not retried until the file changes.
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
            for (song in batch) {
                if (shouldStop()) return Outcome.Stopped
                if (nowMs() - start >= budgetMs) return Outcome.BudgetUsed
                attempted += song.id
                val info = scanOne(song, shouldStop) ?: return Outcome.Stopped
                store.write(song, info)
                onProgress(++scanned)
            }
        }
    }

    /** Null when stopped half-way; otherwise the result to store (failed decode = state 2). */
    private suspend fun scanOne(song: Song, shouldStop: () -> Boolean): R128Info? {
        val sig = R128Info.fileSig(song.fileSize, song.lastModifiedMs)
        val stream = try {
            decoder.open(song.filePath)
        } catch (t: Throwable) {
            coroutineContext.ensureActive()
            return failed(sig)
        }
        try {
            val meter = try {
                R128Meter(stream.sampleRate, stream.channelCount)
            } catch (_: IllegalArgumentException) {
                return failed(sig) // rate or channel layout the meter does not support
            }
            while (true) {
                coroutineContext.ensureActive()
                if (shouldStop()) return null
                val chunk: PcmChunk? = try {
                    stream.read()
                } catch (t: Throwable) {
                    coroutineContext.ensureActive()
                    return failed(sig)
                }
                if (chunk == null) break
                meter.process(chunk.channels, chunk.frames)
            }
            val r = meter.result()
            // Silence or a file shorter than one block: a real result (nothing to level), never retried.
            return R128Info(
                trackLufs = r.lufs.takeIf { it.isFinite() }, peak = r.samplePeak, blocks = r.gatedBlocks,
                state = R128Info.STATE_DONE, fileSig = sig,
            )
        } finally {
            runCatching { stream.close() }
        }
    }

    private fun failed(sig: String?) = R128Info(state = R128Info.STATE_FAILED, fileSig = sig)
}

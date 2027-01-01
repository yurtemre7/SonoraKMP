package de.yurtemre.sonora.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import de.yurtemre.sonora.shared.audio.spectrum.SpectrumAnalyzer
import java.nio.ByteBuffer

/**
 * Read-only tap behind the gain stage, EQ and crossfeed (D-100): it sees the exact PCM the speaker gets, hands it on
 * bit-exact and, while a visualizer is registered on the [SpectrumBus], runs a [SpectrumAnalyzer] over a mono downmix
 * of it. That is why the visualizer needs no RECORD_AUDIO permission: nothing is recorded, the analysis runs on audio the
 * app is already decoding, only 32 band levels leave this class and they are never stored or sent.
 *
 * PCM_16BIT and PCM_FLOAT, any channel count; other encodings leave the processor inactive (skipped, like
 * [CrossfeedProcessor]). Always active once configured for a supported format (never overrides `isActive()`): while
 * [SpectrumBus.enabled] (the setting) is off it copies the buffer through unchanged with no FFT or clock read, so
 * toggling the setting takes effect immediately mid-track. With the setting on but no visualizer on screen it costs
 * one buffer copy and a clock read per buffer. No allocation per buffer.
 *
 * Frames are stamped with the time the audio is due out of the speaker: the tap models the sink as a FIFO that plays
 * what was queued back to back (ExoPlayer fills the AudioTrack ahead of the playhead, so a hop is due "queued audio
 * ahead of it" after it was handed over). A long gap between buffers (pause) keeps the lead the queue had when it
 * stopped. Sonic runs after this tap, so audio counts with the length it is heard for ([SpectrumBus.speed]). Not modelled:
 * Bluetooth/output latency, underruns.
 *
 * Not reachable: when ExoPlayer plays through audio offload or passthrough, PCM never reaches the app, no processor
 * runs and the visualizer shows its idle profile.
 */
@OptIn(UnstableApi::class)
class SpectrumTapProcessor(
    private val bus: SpectrumBus = SpectrumBus.shared,
    private val clock: () -> Long = System::nanoTime,
) : BaseAudioProcessor() {
    private var analyzer: SpectrumAnalyzer? = null
    private var channels = 0
    private var bytesPerSample = 0
    private var sampleRate = 0

    /** Wall-clock time (nanoTime) at which everything handed over so far has been played; 0 = nothing queued. */
    private var queueEndNs = 0L
    private var lastBufferNs = 0L

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            return AudioFormat.NOT_SET
        }
        if (inputAudioFormat.channelCount < 1 || inputAudioFormat.sampleRate < 1) return AudioFormat.NOT_SET
        channels = inputAudioFormat.channelCount
        sampleRate = inputAudioFormat.sampleRate
        bytesPerSample = if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) 2 else 4
        analyzer = null
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: StreamMetadata) { restart() }

    override fun onReset() {
        restart()
        analyzer = null
    }

    private fun restart() {
        queueEndNs = 0L
        lastBufferNs = 0L
        analyzer?.reset()
        bus.flushed()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        if (!bus.enabled) {
            if (queueEndNs != 0L) restart()
            val out = replaceOutputBuffer(size)
            out.put(inputBuffer)
            out.flip()
            return
        }
        val now = clock()
        val frameBytes = channels * bytesPerSample
        val frames = size / frameBytes
        // When the queue ran dry or the player paused, new audio starts after what is still in the sink.
        val lead = if (queueEndNs > 0L && now - lastBufferNs > PAUSE_GAP_NS) {
            (queueEndNs - lastBufferNs).coerceIn(0L, MAX_LEAD_NS)
        } else {
            0L
        }
        val start = if (lead > 0L) now + lead else maxOf(queueEndNs, now)
        val heardRate = sampleRate * bus.speed.toDouble().coerceAtLeast(0.1)
        if (bus.hasConsumers) analyse(inputBuffer, start, frames, heardRate)
        queueEndNs = start + (frames * NANOS / heardRate).toLong()
        lastBufferNs = now
        val out = replaceOutputBuffer(size)
        out.put(inputBuffer)
        out.flip()
    }

    /** Reads [inputBuffer] without touching its position (absolute reads, the buffer keeps its own byte order). */
    private fun analyse(inputBuffer: ByteBuffer, startNs: Long, frames: Int, heardRate: Double) {
        val a = analyzer ?: SpectrumAnalyzer(sampleRate).also { analyzer = it }
        var index = inputBuffer.position()
        val inv = 1f / channels
        for (f in 0 until frames) {
            var sum = 0f
            if (bytesPerSample == 2) {
                for (c in 0 until channels) { sum += inputBuffer.getShort(index) * INV_16; index += 2 }
            } else {
                for (c in 0 until channels) { sum += inputBuffer.getFloat(index); index += 4 }
            }
            if (a.feed(sum * inv)) bus.publish(a.bands, startNs + ((f + 1) * NANOS / heardRate).toLong())
        }
    }

    companion object {
        private const val NANOS = 1_000_000_000L
        private const val INV_16 = 1f / 32768f
        private const val PAUSE_GAP_NS = 300_000_000L
        private const val MAX_LEAD_NS = 1_000_000_000L

        /** Process-wide instance registered in [AudioChain.shared] at app start, behind the crossfeed. */
        val shared: SpectrumTapProcessor = SpectrumTapProcessor()
    }
}

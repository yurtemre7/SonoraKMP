package de.yurtemre.sonora.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import de.yurtemre.sonora.shared.audio.GainMath
import de.yurtemre.sonora.shared.model.CrossfeedStrength
import java.nio.ByteBuffer

/**
 * Tail soft-knee peak limiter registered after [CrossfeedProcessor] and before [SpectrumTapProcessor].
 *
 * Accepts `PCM_FLOAT` only, which is what the chain runs on ([AudioChain.forSink]);
 * `PCM_16BIT` cannot carry > 0 dBFS headroom between stages (upstream processors already
 * protect their own 16-bit quantization), so returning [AudioFormat.NOT_SET] for `PCM_16BIT` avoids waveshaping
 * neutral 16-bit audio or double-limiting already-limited samples.
 *
 * When [shouldLimit] returns `false` (no upstream boost/EQ/crossfeed active), input is copied bit-identical.
 * When `true`, samples at or below [GainMath.KNEE] (0.9 full scale, about -0.9 dBFS) pass unchanged and peaks above
 * the knee are smoothly compressed with [GainMath.softLimit] so output never hard-clips.
 *
 * Always active once configured for `PCM_FLOAT` (never overrides `isActive()`), so ExoPlayer never drops it from the
 * chain snapshot when upstream settings change mid-stream.
 */
@OptIn(UnstableApi::class)
class TailLimiterProcessor(
    private val shouldLimit: () -> Boolean = { true },
) : BaseAudioProcessor() {
    @Throws(UnhandledAudioFormatException::class)
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            // NOT_SET makes the processor inactive (skipped); throwing would fail the whole sink configuration.
            return AudioFormat.NOT_SET
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        if (!shouldLimit()) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        while (inputBuffer.remaining() >= 4) {
            out.putFloat(GainMath.softLimit(inputBuffer.float))
        }
        // A trailing partial sample cannot occur for whole-frame sink input; pass any remainder through unchanged.
        if (inputBuffer.hasRemaining()) out.put(inputBuffer)
        out.flip()
    }

    companion object {
        /** Limits only while one of the stages before it can push a song above full scale; a cut needs no limiter. */
        fun after(gains: GainSchedule, eq: ParametricEqProcessor?, crossfeed: CrossfeedProcessor?) = TailLimiterProcessor(
            shouldLimit = {
                gains.processor.gain > 1f || eq?.canBoost == true ||
                    (crossfeed != null && crossfeed.strength != CrossfeedStrength.Off)
            },
        )
    }
}

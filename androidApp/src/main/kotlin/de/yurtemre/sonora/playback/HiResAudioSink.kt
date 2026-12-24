package de.yurtemre.sonora.playback

import android.media.AudioFormat.ENCODING_PCM_16BIT
import android.media.AudioFormat.ENCODING_PCM_FLOAT
import android.media.MediaFormat
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioSink.AudioSinkConfig
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import androidx.media3.exoplayer.audio.ToFloatPcmAudioProcessor
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import java.nio.ByteBuffer

/** The *Hi-res output* setting (D-150), for every player of the app; read when a song starts. */
object HiResOutput {
    @Volatile var enabled = false
}

/**
 * Plays songs with more than 16 bits as 32-bit floats, with the whole [AudioChain] and speed still working (D-150).
 *
 * ExoPlayer has two ways through [DefaultAudioSink]: everything as 16 bit with all processors, or (its own float
 * output) floats without any of them. A third is needed here. The 16-bit way only shortens samples that are not 16 bit
 * yet, so a hi-res stream is announced to it as 16 bit with as many channels as fill the same bytes: a stereo float
 * frame has the 8 bytes of a 4-channel 16-bit frame. Trimming and all time arithmetic count frames, so they stay
 * exact. [HiResInputProcessor], the first of the chain, knows the real format and hands on real floats.
 *
 * Everything else takes the usual way, untouched: 16-bit songs, surround, a decoder that remaps channels, *Skip silence*
 * (ExoPlayer has it for 16 bit only), and a format this phone refused to play as floats once.
 */
@OptIn(UnstableApi::class)
internal class HiResAudioSink(
    private val sink: AudioSink,
    private val input: HiResInputProcessor,
    private val enabled: () -> Boolean,
) : ForwardingAudioSink(sink) {
    /** Sample rates and channel counts whose float output could not be opened. */
    private val refused = mutableSetOf<Pair<Int, Int>>()
    private var config: AudioSinkConfig? = null
    private var asFloats = false

    /** For decoders that can deliver either: whether floats would be played as floats. */
    fun playsFloats(sampleRate: Int, channels: Int): Boolean =
        enabled() && !skipSilenceEnabled && channels in 1..2 && (sampleRate to channels) !in refused

    override fun configure(audioSinkConfig: AudioSinkConfig) {
        config = audioSinkConfig
        val format = audioSinkConfig.format
        asFloats = canPlayAsFloats(audioSinkConfig)
        input.source = if (asFloats) AudioFormat(format) else null
        sink.configure(if (asFloats) disguised(audioSinkConfig) else audioSinkConfig)
    }

    private fun canPlayAsFloats(config: AudioSinkConfig): Boolean {
        val format = config.format
        return Util.isEncodingHighResolutionPcm(format.pcmEncoding) &&
            Util.getPcmFrameSize(format.pcmEncoding, format.channelCount) % 2 == 0 && // not so for 24-bit mono
            config.outputChannelMapping == null &&
            playsFloats(format.sampleRate, format.channelCount)
    }

    private fun disguised(config: AudioSinkConfig): AudioSinkConfig {
        val real = config.format
        val format = real.buildUpon()
            .setChannelCount(Util.getPcmFrameSize(real.pcmEncoding, real.channelCount) / 2)
            .setChannelMask(Format.NO_VALUE)
            .setPcmEncoding(C.ENCODING_PCM_16BIT)
            .build()
        return AudioSinkConfig.Builder(format).setTimeline(config.timeline).setMediaPeriodId(config.mediaPeriodId).build()
    }

    /** Takes effect at once, like without hi-res: the song goes on the other way. */
    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) {
        super.setSkipSilenceEnabled(skipSilenceEnabled)
        config?.let { if (canPlayAsFloats(it) != asFloats) configure(it) }
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean = try {
        super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    } catch (e: AudioSink.InitializationException) {
        val current = config
        if (!asFloats || current == null) throw e
        Log.w(TAG, "No float output for ${current.format}, playing it as 16 bit", e)
        refused += current.format.sampleRate to current.format.channelCount
        sink.flush()
        configure(current)
        false // the renderer brings the same buffer again
    }

    override fun reset() {
        config = null
        super.reset()
    }

    companion object {
        private const val TAG = "HiResAudioSink"

        fun create(
            builder: DefaultAudioSink.Builder,
            chain: AudioChain,
            enabled: () -> Boolean = { HiResOutput.enabled },
        ): HiResAudioSink {
            val input = HiResInputProcessor()
            return HiResAudioSink(builder.setAudioProcessorChain(SinkChain(chain.forSink(input))).build(), input, enabled)
        }
    }
}

/**
 * What the FFmpeg renderer sees of the sink: it only decodes to floats when the sink says it plays them directly. (The
 * renderer for the phone's decoders asks [HiResAudioSink.playsFloats], so that 16-bit and lossy songs stay as they are.)
 */
@OptIn(UnstableApi::class)
internal class FloatFriendlySink(private val sink: HiResAudioSink) : ForwardingAudioSink(sink) {
    override fun getFormatSupport(format: Format): Int =
        if (format.pcmEncoding == C.ENCODING_PCM_FLOAT && sink.playsFloats(format.sampleRate, format.channelCount)) {
            AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
        } else {
            super.getFormatSupport(format)
        }
}

/** First in the sink: turns the bytes [HiResAudioSink] announced as 16 bit into the floats they stand for. */
@OptIn(UnstableApi::class)
internal class HiResInputProcessor : BaseAudioProcessor() {
    /** The real format of the stream that is being configured; null when it needs no conversion. */
    var source: AudioFormat? = null

    private var pending: AudioFormat? = null
    private var converter: ToFloatPcmAudioProcessor? = null

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val real = source
        pending = real
        return if (real == null) AudioFormat.NOT_SET else AudioFormat(real.sampleRate, real.channelCount, C.ENCODING_PCM_FLOAT)
    }

    override fun onFlush(streamMetadata: StreamMetadata) {
        // Only now is the stream before this one through.
        converter = pending?.takeIf { it.encoding != C.ENCODING_PCM_FLOAT }?.let { real ->
            ToFloatPcmAudioProcessor().also {
                it.configure(real)
                it.flush(streamMetadata)
            }
        }
    }

    override fun onReset() {
        source = null
        pending = null
        converter = null
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val floats = converter?.let { it.queueInput(inputBuffer); it.output } ?: inputBuffer
        val out = replaceOutputBuffer(floats.remaining())
        while (floats.remaining() >= 4) {
            val sample = floats.float
            // As in ExoPlayer's 16 bit, nothing over full scale comes in. A NaN would stay in the filters for good.
            out.putFloat(if (sample.isFinite()) sample.coerceIn(-1f, 1f) else 0f)
        }
        out.flip()
    }
}

/** ExoPlayer's own chain (the app's processors, silence skipping, speed), except that floats may reach its end. */
@OptIn(UnstableApi::class)
private class SinkChain(processors: Array<AudioProcessor>) : AudioProcessorChain {
    private val silence = SilenceSkippingAudioProcessor()
    private val sonic = SonicAudioProcessor()
    private val all = arrayOf(*processors, Pcm16Only(silence), sonic)

    override fun getAudioProcessors(): Array<AudioProcessor> = all

    override fun applyPlaybackParameters(playbackParameters: PlaybackParameters): PlaybackParameters {
        sonic.setSpeed(playbackParameters.speed)
        sonic.setPitch(playbackParameters.pitch)
        return playbackParameters
    }

    override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean): Boolean {
        silence.setEnabled(skipSilenceEnabled)
        return skipSilenceEnabled
    }

    override fun getMediaDuration(playoutDuration: Long): Long =
        if (sonic.isActive) sonic.getMediaDuration(playoutDuration) else playoutDuration

    override fun getSkippedOutputFrameCount(): Long = silence.skippedFrames
}

/** [processor] for 16-bit sound; other sound passes it by, where the processor itself would refuse the whole stream. */
@OptIn(UnstableApi::class)
private class Pcm16Only(private val processor: AudioProcessor) : AudioProcessor by processor {
    private var fits = false

    override fun configure(inputAudioFormat: AudioFormat): AudioFormat {
        fits = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT
        return if (fits) processor.configure(inputAudioFormat) else AudioFormat.NOT_SET
    }

    override fun isActive(): Boolean = fits && processor.isActive

    // Kotlin's delegation leaves out the default methods of Java interfaces.
    override fun getDurationAfterProcessorApplied(durationUs: Long): Long = processor.getDurationAfterProcessorApplied(durationUs)

    override fun flush(streamMetadata: StreamMetadata) = processor.flush(streamMetadata)
}

/**
 * Opens a decoder again without the wish for floats when it refuses them, so a song never fails to play over it.
 * [HiResOutput] is what brings that wish in ([GainAwareAudioRenderer]).
 */
@OptIn(UnstableApi::class)
internal class FloatOptionalCodecFactory(private val factory: MediaCodecAdapter.Factory) : MediaCodecAdapter.Factory {
    override fun createAdapter(configuration: MediaCodecAdapter.Configuration): MediaCodecAdapter = try {
        factory.createAdapter(configuration)
    } catch (e: Exception) {
        val format = configuration.mediaFormat
        if (!format.wantsFloats()) throw e
        Log.w("FloatOptionalCodec", "${configuration.codecInfo.name} refuses floats, using 16 bit", e)
        format.setInteger(MediaFormat.KEY_PCM_ENCODING, ENCODING_PCM_16BIT)
        factory.createAdapter(configuration)
    }

    private fun MediaFormat.wantsFloats() =
        containsKey(MediaFormat.KEY_PCM_ENCODING) && getInteger(MediaFormat.KEY_PCM_ENCODING) == ENCODING_PCM_FLOAT
}

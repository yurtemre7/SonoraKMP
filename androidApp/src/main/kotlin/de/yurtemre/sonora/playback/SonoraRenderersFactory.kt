package de.yurtemre.sonora.playback

import android.content.Context
import android.media.AudioFormat
import android.media.MediaFormat
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.DefaultMediaCodecAdapterFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource

/**
 * Renderers factory for the app's player (PR 0 of docs/AUDIO_DESIGN.md). Extension renderers are only a fallback
 * (platform decoders win), and the audio sink runs the [AudioChain] processors ahead of ExoPlayer's Sonic stage.
 * The platform-codec audio renderer is replaced by [GainAwareAudioRenderer] so the gain switches per track at the
 * exact sample (PR 4e). The extension (FFmpeg) renderers are not hooked: they use [QueueController]'s item-transition
 * fallback.
 */
@OptIn(UnstableApi::class)
class SonoraRenderersFactory(
    context: Context,
    private val chain: AudioChain = AudioChain.shared,
) : DefaultRenderersFactory(context) {
    init {
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
        // A platform decoder that fails to initialise falls back to the next decoder (then the extension renderer)
        // instead of ending playback with an error.
        setEnableDecoderFallback(true)
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink = HiResAudioSink.create(
        // ExoPlayer's own float output stays off (enableFloatOutput is its default): it would skip the whole chain.
        DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams),
        chain,
    )

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        renderers: ArrayList<Renderer>,
    ) {
        super.buildAudioRenderers(
            context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback,
            if (audioSink is HiResAudioSink) FloatFriendlySink(audioSink) else audioSink, eventHandler, eventListener, renderers,
        )
        // The stock platform-codec renderer was never enabled yet; swap it for the gain-aware subclass in place so the
        // extension renderers keep their fallback order.
        val index = renderers.indexOfFirst { it.javaClass == MediaCodecAudioRenderer::class.java }
        if (index >= 0) {
            renderers[index] = GainAwareAudioRenderer(
                context, FloatOptionalCodecFactory(DefaultMediaCodecAdapterFactory(context)), mediaCodecSelector, enableDecoderFallback,
                eventHandler, eventListener, audioSink, chain.gains,
            )
        }
    }
}

/**
 * [MediaCodecAudioRenderer] that arms each stream's gain and applies it when the renderer starts handing that stream's
 * samples to the audio sink. ExoPlayer calls [onStreamChanged] for every new media period (the periodUid in
 * `mediaPeriodId` is the key [QueueController] puts in [GainSchedule]); the renderer then calls
 * [onProcessedStreamChange] once the previous stream's last buffer has been fully handed to the sink, which runs on the
 * playback thread right before the new stream's first buffer is queued through the gain processor. The first stream
 * after (re)enabling gets no such callback, so it is applied immediately (the sink holds no older audio then).
 * Any mismatch (seeks, resets) is corrected by [QueueController]'s player-level item transition handling.
 */
@OptIn(UnstableApi::class)
internal class GainAwareAudioRenderer(
    context: Context,
    codecAdapterFactory: MediaCodecAdapter.Factory,
    mediaCodecSelector: MediaCodecSelector,
    enableDecoderFallback: Boolean,
    eventHandler: Handler,
    eventListener: AudioRendererEventListener,
    private val audioSink: AudioSink,
    private val gains: GainSchedule,
) : MediaCodecAudioRenderer(
    context, codecAdapterFactory, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, audioSink,
) {
    /** Period uids whose stream change has not been processed yet (playback thread only). */
    private val pending = ArrayDeque<Any?>()
    private var hasStream = false

    override fun onStreamChanged(
        formats: Array<Format>,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) {
        val uid = mediaPeriodId.periodUid
        if (!hasStream) {
            hasStream = true
            gains.applyAtBoundary(uid)
        } else {
            // Queued before super: when everything older was already output, super calls onProcessedStreamChange itself.
            pending.addLast(uid)
        }
        super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
    }

    /** A lossless song with more than 16 bits is decoded to floats, if they are played as such (D-150). */
    public override fun getMediaFormat(
        format: Format,
        codecMimeType: String,
        codecMaxInputSize: Int,
        codecOperatingRate: Float,
    ): MediaFormat = super.getMediaFormat(format, codecMimeType, codecMaxInputSize, codecOperatingRate).also {
        if (format.sampleMimeType != MimeTypes.AUDIO_RAW && Util.isEncodingHighResolutionPcm(format.pcmEncoding) &&
            (audioSink as? HiResAudioSink)?.playsFloats(format.sampleRate, format.channelCount) == true
        ) {
            it.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT)
        }
    }

    override fun onProcessedStreamChange() {
        super.onProcessedStreamChange()
        val uid = pending.removeFirstOrNull() ?: return
        gains.applyAtBoundary(uid)
    }

    override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) {
        pending.clear()
        super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame)
    }

    override fun onDisabled() {
        pending.clear()
        hasStream = false
        super.onDisabled()
    }
}

package de.yurtemre.sonora.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink

/**
 * Renderers factory for the app's player (PR 0 of docs/AUDIO_DESIGN.md). Extension renderers are only a fallback
 * (platform decoders win), and the audio sink runs the [AudioChain] processors ahead of ExoPlayer's Sonic stage.
 */
@OptIn(UnstableApi::class)
class SonoraRenderersFactory(
    context: Context,
    private val chain: AudioChain = AudioChain.shared,
) : DefaultRenderersFactory(context) {
    init {
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink = DefaultAudioSink.Builder(context)
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
        .setAudioProcessorChain(DefaultAudioSink.DefaultAudioProcessorChain(*chain.snapshot()))
        .build()
}

package de.yurtemre.sonora.playback

import android.os.Handler
import android.os.Looper
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SonoraRenderersFactoryTest {
    @Test fun gainAwareAudioRendererComesBeforeAnyExtensionAudioRenderer() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val factory = SonoraRenderersFactory(context, AudioChain())
        val renderers = factory.createRenderers(
            Handler(Looper.getMainLooper()),
            object : VideoRendererEventListener {},
            object : AudioRendererEventListener {},
            TextOutput { },
            MetadataOutput { },
        ).toList()
        val gainAware = renderers.indexOfFirst { it is GainAwareAudioRenderer }
        assertTrue("renderers: ${renderers.map { it.javaClass.simpleName }}", gainAware >= 0)
        // An FFmpeg extension renderer, when linked in, is only the fallback behind the platform decoder.
        val extension = renderers.indexOfFirst { it.javaClass.simpleName.contains("FfmpegAudio", ignoreCase = true) }
        if (extension >= 0) assertTrue("gain-aware $gainAware, extension $extension", gainAware < extension)
    }
}

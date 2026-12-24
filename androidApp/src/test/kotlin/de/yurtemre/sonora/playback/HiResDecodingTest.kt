package de.yurtemre.sonora.playback

import android.media.AudioFormat
import android.media.MediaFormat
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** Which songs the decoders are asked to deliver as floats. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class HiResDecodingTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @After fun switchOff() { HiResOutput.enabled = false }

    private fun song(mime: String, encoding: Int, channels: Int = 2) = Format.Builder()
        .setSampleMimeType(mime).setPcmEncoding(encoding).setChannelCount(channels).setSampleRate(96_000).build()

    private fun asksForFloats(song: Format): Boolean {
        val renderer = SonoraRenderersFactory(context, AudioChain()).createRenderers(
            Handler(Looper.getMainLooper()), object : VideoRendererEventListener {}, object : AudioRendererEventListener {},
            TextOutput { }, MetadataOutput { },
        ).filterIsInstance<GainAwareAudioRenderer>().single()
        val format = renderer.getMediaFormat(song, song.sampleMimeType!!, 1000, 1f)
        return format.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
            format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
    }

    @Test fun onlySongsWithMoreThan16BitsAreDecodedToFloats() {
        HiResOutput.enabled = true
        assertEquals(true, asksForFloats(song(MimeTypes.AUDIO_FLAC, C.ENCODING_PCM_24BIT)))
        assertEquals(true, asksForFloats(song(MimeTypes.AUDIO_ALAC, C.ENCODING_PCM_24BIT)))
        assertEquals(false, asksForFloats(song(MimeTypes.AUDIO_FLAC, C.ENCODING_PCM_16BIT)))
        assertEquals(false, asksForFloats(song(MimeTypes.AUDIO_MPEG, Format.NO_VALUE)))
        assertEquals(false, asksForFloats(song(MimeTypes.AUDIO_FLAC, C.ENCODING_PCM_24BIT, channels = 6)))
    }

    @Test fun nothingIsDecodedToFloatsWhileSwitchedOff() {
        assertFalse(asksForFloats(song(MimeTypes.AUDIO_FLAC, C.ENCODING_PCM_24BIT)))
    }

    @Test fun theBundledDecoderDeliversFloatsOnlyWhileTheyArePlayed() {
        val sink = FloatFriendlySink(HiResAudioSink.create(DefaultAudioSink.Builder(context), AudioChain()))
        val floats = Util.getPcmFormat(C.ENCODING_PCM_FLOAT, 2, 96_000)
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_WITH_TRANSCODING, sink.getFormatSupport(floats))
        HiResOutput.enabled = true
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, sink.getFormatSupport(floats))
        sink.setSkipSilenceEnabled(true)
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_WITH_TRANSCODING, sink.getFormatSupport(floats))
    }

    // --- a decoder that can't ---

    private val asked = mutableListOf<Int?>()

    private fun open(format: MediaFormat, refuses: (Int?) -> Boolean) {
        val info = MediaCodecInfo.newInstance("c2.test", MimeTypes.AUDIO_FLAC, MimeTypes.AUDIO_FLAC, null, false, true, false, false, false)
        val factory = FloatOptionalCodecFactory {
            val encoding = if (it.mediaFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) it.mediaFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) else null
            asked += encoding
            if (refuses(encoding)) throw IOException("refused")
            throw Opened()
        }
        factory.createAdapter(
            MediaCodecAdapter.Configuration.createForAudioDecoding(info, format, song(MimeTypes.AUDIO_FLAC, C.ENCODING_PCM_24BIT), null, null),
        )
    }

    private class Opened : Error()

    private fun floatFormat() = MediaFormat().apply { setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT) }

    @Test fun aDecoderThatRefusesFloatsIsOpenedFor16Bit() {
        assertThrows(Opened::class.java) { open(floatFormat()) { it == AudioFormat.ENCODING_PCM_FLOAT } }
        assertEquals(listOf<Int?>(AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_16BIT), asked)
    }

    @Test fun otherDecoderErrorsAreNotHidden() {
        assertThrows(IOException::class.java) { open(MediaFormat()) { true } }
        assertEquals(listOf<Int?>(null), asked)
    }
}

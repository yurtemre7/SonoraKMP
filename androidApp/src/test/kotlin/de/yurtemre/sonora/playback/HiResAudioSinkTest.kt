package de.yurtemre.sonora.playback

import android.media.AudioDeviceInfo
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioOutputProvider.FormatConfig
import androidx.media3.exoplayer.audio.AudioOutputProvider.FormatSupport
import androidx.media3.exoplayer.audio.AudioOutputProvider.OutputConfig
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.audio.eq.EqProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/** ExoPlayer's real audio sink with the app's chain in it; only the phone's audio output is replaced by a recorder. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class HiResAudioSinkTest {
    private val rate = 96_000
    private val outputs = mutableListOf<RecordedOutput>()
    private var refuseFloat = false
    private var hiRes = true
    private val chain = AudioChain()
    private lateinit var sink: AudioSink

    @Before fun setUp() {
        sink = HiResAudioSink.create(DefaultAudioSink.Builder(ApplicationProvider.getApplicationContext()).setAudioOutputProvider(Recorder()), chain) { hiRes }
        sink.play()
    }

    // --- what comes out ---

    @Test fun a24BitSongKeepsEveryBit() {
        val song = quietRamp()
        play(song.as24Bit(), format(C.ENCODING_PCM_24BIT))
        assertEquals(C.ENCODING_PCM_FLOAT, outputs.single().config.encoding)
        assertEquals(rate, outputs.single().config.sampleRate)
        assertEquals(android.media.AudioFormat.CHANNEL_OUT_STEREO, outputs.single().config.channelMask)
        assertEquals(song.toList(), outputs.single().as24Bit())
    }

    @Test fun decodedFloatsKeepEveryBit() {
        val song = quietRamp()
        play(floats(song.size) { song[it] / FULL_24 }, format(C.ENCODING_PCM_FLOAT))
        assertEquals(song.toList(), outputs.single().as24Bit())
    }

    @Test fun a32BitMonoSongIsPlayedAsFloats() {
        val input = buffer(4 * 1000) { for (i in 0 until 1000) putInt(i shl 8) }
        play(input, format(C.ENCODING_PCM_32BIT, channels = 1))
        assertEquals(android.media.AudioFormat.CHANNEL_OUT_MONO, outputs.single().config.channelMask)
        assertEquals(List(1000) { it }, outputs.single().as24Bit())
    }

    @Test fun brokenFloatsNeverReachTheFilters() {
        val bad = floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY, 3f, -3f)
        play(floats(4) { bad[it] }, format(C.ENCODING_PCM_FLOAT))
        assertEquals(listOf(0f, 0f, 1f, -1f), outputs.single().floats())
    }

    // --- normal songs and the switch ---

    @Test fun a16BitSongTakesTheUsualPath() {
        play(shorts(2000) { it - 1000 }, format(C.ENCODING_PCM_16BIT))
        assertEquals(C.ENCODING_PCM_16BIT, outputs.single().config.encoding)
        assertEquals(List(2000) { it - 1000 }, outputs.single().shorts())
    }

    @Test fun switchedOffEverySongTakesTheUsualPath() {
        hiRes = false
        play(quietRamp().as24Bit(), format(C.ENCODING_PCM_24BIT))
        assertEquals(C.ENCODING_PCM_16BIT, outputs.single().config.encoding)
    }

    @Test fun surroundTakesTheUsualPath() {
        play(floats(6 * 500) { 0.1f }, format(C.ENCODING_PCM_FLOAT, channels = 6))
        assertEquals(C.ENCODING_PCM_16BIT, outputs.single().config.encoding)
    }

    // --- the sound settings still work ---

    @Test fun volumeLevellingAndEqualizerApply() {
        chain.gains.processor.setGain(0.5f, immediate = true)
        rebuildWith(ParametricEqProcessor().also { it.profile = EqProfile(preampDb = -20.0) })
        play(floats(2000) { 0.8f }, format(C.ENCODING_PCM_FLOAT))
        outputs.single().floats().drop(200).forEach { assertEquals(0.04f, it, 0.0001f) }
    }

    @Test fun aBoostIsLimitedInsteadOfClipped() {
        chain.gains.processor.setGain(2f, immediate = true)
        rebuildWith(TailLimiterProcessor.after(chain.gains, null, null))
        play(floats(2 * rate) { 0.9f * sine(it / 2) }, format(C.ENCODING_PCM_FLOAT))
        assertTrue(outputs.single().floats().maxOf { abs(it) } in 0.95f..1f)
    }

    @Test fun speedApplies() {
        sink.playbackParameters = PlaybackParameters(2f)
        play(floats(2 * rate) { 0.5f * sine(it / 2) }, format(C.ENCODING_PCM_FLOAT))
        assertEquals(C.ENCODING_PCM_FLOAT, outputs.single().config.encoding)
        assertEquals((rate + LEAD_IN) / 2.0, outputs.single().frames.toDouble(), rate * 0.02)
        assertEquals(0.5f, outputs.single().floats().maxOf { abs(it) }, 0.02f)
    }

    @Test fun skippingSilenceStillWorks() {
        sink.setSkipSilenceEnabled(true)
        play(oneSecondThenSilence(), format(C.ENCODING_PCM_FLOAT))
        assertTrue("${outputs.single().frames}", outputs.single().frames < 2 * rate)
    }

    @Test fun skippingSilenceCanBeSwitchedOnDuringASong() {
        val format = format(C.ENCODING_PCM_FLOAT)
        configure(format)
        feed(floats(2 * rate) { 0.5f * sine(it / 2) }, 0)
        sink.setSkipSilenceEnabled(true)
        feed(oneSecondThenSilence(), 1_000_000)
        end()
        assertEquals(listOf(C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_16BIT), outputs.map { it.config.encoding })
        assertEquals(rate, outputs[0].frames)
        assertTrue("${outputs[1].frames}", outputs[1].frames < 2 * rate)
    }

    // --- from song to song ---

    @Test fun songsOfTheSameKindFollowWithoutAGap() {
        val song = quietRamp()
        val format = format(C.ENCODING_PCM_24BIT)
        configure(format)
        leadIn(format)
        feed(song.as24Bit(), LEAD_IN * 1_000_000L / rate)
        configure(format)
        feed(song.as24Bit(), (LEAD_IN + song.size / 2) * 1_000_000L / rate)
        end()
        assertEquals(song.toList() + song.toList(), outputs.single().as24Bit())
    }

    @Test fun encoderPaddingIsTrimmed() {
        val song = quietRamp()
        val format = format(C.ENCODING_PCM_24BIT).buildUpon().setEncoderDelay(100).setEncoderPadding(50).build()
        configure(format)
        leadIn(format)
        feed(song.as24Bit(), (LEAD_IN - 100) * 1_000_000L / rate)
        configure(format(C.ENCODING_PCM_24BIT)) // the end is trimmed when another song follows
        feed(song.as24Bit(), (LEAD_IN - 150 + song.size / 2) * 1_000_000L / rate)
        end()
        assertEquals(song.toList().subList(200, song.size - 100) + song.toList(), outputs.single().as24Bit())
    }

    @Test fun normalAndHiResSongsTakeTurns() {
        configure(format(C.ENCODING_PCM_16BIT))
        feed(shorts(2 * rate) { 100 }, 0)
        configure(format(C.ENCODING_PCM_24BIT))
        feed(IntArray(2 * rate) { 77 }.as24Bit(), 1_000_000)
        configure(format(C.ENCODING_PCM_16BIT))
        feed(shorts(2 * rate) { 200 }, 2_000_000)
        end()
        assertEquals(
            listOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_16BIT), outputs.map { it.config.encoding },
        )
        assertEquals(List(2 * (rate - LEAD_IN)) { 77 }, outputs[1].as24Bit())
        assertEquals(List(2 * (rate - LEAD_IN)) { 200 }, outputs[2].shorts())
    }

    @Test fun thePositionCountsRealTime() {
        configure(format(C.ENCODING_PCM_24BIT))
        feed(IntArray(2 * rate) { 1 }.as24Bit(), 0)
        assertEquals(1_000_000.0, sink.getCurrentPositionUs(false).toDouble(), 1000.0)
    }

    // --- phones that can't ---

    @Test fun aRefusedFloatOutputFallsBackAndTheSongPlaysInFull() {
        refuseFloat = true
        val format = format(C.ENCODING_PCM_24BIT)
        play(IntArray(4000) { 1000 shl 8 }.as24Bit(), format)
        assertEquals(C.ENCODING_PCM_16BIT, outputs.single().config.encoding)
        assertEquals(List(4000) { 1000 }, outputs.single().shorts())

        // The next song doesn't try again.
        val before = SystemClock.elapsedRealtime()
        configure(format)
        feed(IntArray(4000) { 1000 shl 8 }.as24Bit(), (LEAD_IN + 2000) * 1_000_000L / rate)
        assertEquals(before, SystemClock.elapsedRealtime())
        assertEquals(1, outputs.size)
    }

    // --- helpers ---

    private fun rebuildWith(vararg processors: androidx.media3.common.audio.AudioProcessor) {
        processors.forEach(chain::register)
        setUp()
    }

    private fun format(encoding: Int, channels: Int = 2): Format = Util.getPcmFormat(encoding, channels, rate)

    private fun configure(format: Format) = sink.configure(AudioSink.AudioSinkConfig.Builder(format).build())

    private fun play(input: ByteBuffer, format: Format) {
        configure(format)
        leadIn(format)
        feed(input, LEAD_IN * 1_000_000L / rate)
        end()
    }

    /** ExoPlayer fades each new output in over 20 ms: silence for that long, which the recorder leaves out again. */
    private fun leadIn(format: Format) =
        feed(buffer(LEAD_IN * Util.getPcmFrameSize(format.pcmEncoding, format.channelCount)) { while (hasRemaining()) put(0) }, 0)

    private fun feed(input: ByteBuffer, timeUs: Long) {
        var tries = 0
        while (!sink.handleBuffer(input, timeUs, 1)) {
            check(tries++ < 100) { "the sink takes no more audio" }
            SystemClock.sleep(20)
        }
    }

    private fun end() {
        var tries = 0
        do { sink.playToEndOfStream(); check(tries++ < 100) } while (!sink.isEnded)
    }

    /** Values far below what 16 bit can hold, and some above. */
    private fun quietRamp() = IntArray(8000) { it * 7 - 28_000 }

    private fun sine(frame: Int) = sin(2 * PI * 440 * frame / rate).toFloat()

    private fun oneSecondThenSilence() = floats(6 * rate) { if (it < 2 * rate) 0.5f * sine(it / 2) else 0f }

    private fun buffer(bytes: Int, fill: ByteBuffer.() -> Unit): ByteBuffer =
        ByteBuffer.allocateDirect(bytes).order(ByteOrder.LITTLE_ENDIAN).apply(fill).apply { flip() }

    private fun floats(count: Int, value: (Int) -> Float) = buffer(count * 4) { repeat(count) { putFloat(value(it)) } }

    private fun shorts(count: Int, value: (Int) -> Int) = buffer(count * 2) { repeat(count) { putShort(value(it).toShort()) } }

    private fun IntArray.as24Bit() = buffer(size * 3) {
        this@as24Bit.forEach { put(it.toByte()); put((it shr 8).toByte()); put((it shr 16).toByte()) }
    }

    private class RecordedOutput(val config: OutputConfig) : AudioOutput {
        private val written = ByteArrayOutputStream()
        private val channels = Integer.bitCount(config.channelMask)
        private val frameBytes = channels * Util.getByteDepth(config.encoding)
        val frames get() = written.size() / frameBytes

        private fun read() = ByteBuffer.wrap(written.toByteArray()).order(ByteOrder.nativeOrder())
        fun floats() = read().asFloatBuffer().let { b -> List(b.remaining()) { b.get() } }.drop(LEAD_IN * channels)
        fun shorts() = read().asShortBuffer().let { b -> List(b.remaining()) { b.get().toInt() } }.drop(LEAD_IN * channels)
        fun as24Bit() = floats().map { (it * FULL_24).also { v -> assertEquals(v.roundToInt().toFloat(), v, 0f) }.roundToInt() }

        override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long): Boolean {
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)
            written.write(bytes)
            return true
        }

        override fun getPositionUs() = frames * 1_000_000L / config.sampleRate // all of it was heard
        override fun getAudioSessionId() = 1
        override fun getSampleRate() = config.sampleRate
        override fun getBufferSizeInFrames() = 10_000L
        override fun getPlaybackParameters(): PlaybackParameters = PlaybackParameters.DEFAULT
        override fun isOffloadedPlayback() = false
        override fun isStalled() = false
        override fun play() = Unit
        override fun pause() = Unit
        override fun flush() = Unit
        override fun stop() = Unit
        override fun release() = Unit
        override fun setVolume(volume: Float) = Unit
        override fun addListener(listener: AudioOutput.Listener) = Unit
        override fun removeListener(listener: AudioOutput.Listener) = Unit
        override fun setPlaybackParameters(playbackParams: PlaybackParameters) = Unit
        override fun setOffloadDelayPadding(delayInFrames: Int, paddingInFrames: Int) = Unit
        override fun setOffloadEndOfStream() = Unit
        override fun attachAuxEffect(effectId: Int) = Unit
        override fun setAuxEffectSendLevel(level: Float) = Unit
        override fun setPreferredDevice(preferredDevice: AudioDeviceInfo?) = Unit
    }

    private inner class Recorder : AudioOutputProvider {
        override fun getFormatSupport(formatConfig: FormatConfig): FormatSupport = FormatSupport.Builder()
            .setFormatSupportLevel(AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY).build()

        override fun getOutputConfig(formatConfig: FormatConfig): OutputConfig = OutputConfig.Builder()
            .setEncoding(formatConfig.format.pcmEncoding)
            .setSampleRate(formatConfig.format.sampleRate)
            .setChannelMask(Util.getAudioTrackChannelConfig(formatConfig.format.channelCount))
            .setBufferSize(100_000)
            .build()

        override fun getAudioOutput(config: OutputConfig): AudioOutput {
            if (refuseFloat && config.encoding == C.ENCODING_PCM_FLOAT) throw AudioOutputProvider.InitializationException()
            return RecordedOutput(config).also(outputs::add)
        }

        override fun addListener(listener: AudioOutputProvider.Listener) = Unit
        override fun removeListener(listener: AudioOutputProvider.Listener) = Unit
        override fun release() = Unit
    }

    private companion object {
        const val FULL_24 = 8_388_608f
        const val LEAD_IN = 2000
    }
}

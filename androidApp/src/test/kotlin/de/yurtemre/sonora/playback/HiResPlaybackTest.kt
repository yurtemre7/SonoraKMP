package de.yurtemre.sonora.playback

import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.testing.ClockedAudioTrack
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioTrack
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import kotlin.math.roundToInt

/** The app's own player with real 24-bit WAV files, up to what Android's audio output is given. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, shadows = [ClockedAudioTrack::class])
class HiResPlaybackTest {
    @get:Rule val folder = TemporaryFolder()
    private val tracks = Collections.synchronizedMap(LinkedHashMap<AudioTrack, ByteArrayOutputStream>())
    private val listener = ShadowAudioTrack.OnAudioDataWrittenListener { track, bytes, _ ->
        tracks.getOrPut(track) { ByteArrayOutputStream() }.write(bytes)
    }

    @Before fun listen() = ShadowAudioTrack.addAudioDataListener(listener)

    @After fun clean() {
        ShadowAudioTrack.removeAudioDataListener(listener)
        HiResOutput.enabled = false
    }

    /** Half a second each at 96 kHz, one value per song, so every sample tells which song it is from. */
    private fun wav(name: String, value: Int): File {
        val frames = 48_000
        val data = ByteBuffer.allocate(44 + frames * 6).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + frames * 6).put("WAVEfmt ".toByteArray()).putInt(16)
        data.putShort(1).putShort(2).putInt(96_000).putInt(96_000 * 6).putShort(6).putShort(24)
        data.put("data".toByteArray()).putInt(frames * 6)
        repeat(frames * 2) { data.put(value.toByte()).put((value shr 8).toByte()).put((value shr 16).toByte()) }
        return folder.newFile(name).apply { writeBytes(data.array()) }
    }

    private fun playBoth() {
        val player = PlayerFactory.create(ApplicationProvider.getApplicationContext(), chain = AudioChain())
        player.setMediaItems(listOf(wav("a.wav", 77), wav("b.wav", 99)).map { MediaItem.fromUri(it.toURI().toString()) })
        player.prepare()
        player.play()
        val giveUp = System.nanoTime() + 20_000_000_000
        while (player.playbackState != Player.STATE_ENDED && player.playerError == null && System.nanoTime() < giveUp) {
            Thread.sleep(1) // the playback thread reads the files in real time
            shadowOf(Looper.getMainLooper()).idle()
            SystemClock.sleep(5)
        }
        assertNull(player.playerError)
        assertEquals(Player.STATE_ENDED, player.playbackState)
        player.release()
    }

    @Test fun two24BitSongsPlayInFullWithoutAGap() {
        HiResOutput.enabled = true
        playBoth()
        val (track, bytes) = tracks.entries.single()
        assertEquals(AudioFormat.ENCODING_PCM_FLOAT, track.audioFormat)
        assertEquals(96_000, track.sampleRate)
        val floats = ByteBuffer.wrap(bytes.toByteArray()).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val samples = List(floats.remaining()) { (floats.get() * 8_388_608f).roundToInt() }
        val fadeIn = 2 * 1920 // ExoPlayer fades a new output in over 20 ms
        assertEquals(List(96_000 - fadeIn) { 77 } + List(96_000) { 99 }, samples.drop(fadeIn))
    }

    @Test fun switchedOffTheSameSongsPlayAs16Bit() {
        playBoth()
        assertEquals(listOf(AudioFormat.ENCODING_PCM_16BIT), tracks.keys.map { it.audioFormat })
    }
}

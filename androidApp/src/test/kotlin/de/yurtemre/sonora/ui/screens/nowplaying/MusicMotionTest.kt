package de.yurtemre.sonora.ui.screens.nowplaying

import android.app.Application
import android.graphics.Bitmap
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.playback.SpectrumBus
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.PlayerUiState
import de.yurtemre.sonora.shared.model.DropTiming
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.shared.model.SongMoment
import de.yurtemre.sonora.shared.repo.api.SongShapeRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.testing.FakePlayback
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.components.backdrop.DEMO_COVER
import de.yurtemre.sonora.ui.theme.LocalReduceMotion
import de.yurtemre.sonora.ui.theme.SonoraTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.loadKoinModules
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

/** Now playing moves with the bass and the drops (D-169). The clock, the position and what is heard are set by hand. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MusicMotionTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val song = testSong(1, "Now").copy(artworkPath = DEMO_COVER, seedColor = 0xFF2A9D8F.toInt())
    private val playback = FakePlayback(current = song)
    private var position = 0L
    private var nowNs = 1_000_000_000L
    private val bus = SpectrumBus { nowNs }
    private val motion = MusicMotion()
    private val timing = DropTiming(listOf(SongMoment(60_000, SongMoment.Kind.Drop)))

    @Before fun setUp() {
        startTestKoin(app, songs = listOf(song), playback = object : PlaybackConnection by playback {
            override fun currentPositionMs() = position
        })
        loadKoinModules(module { single { bus } })
        compose.mainClock.autoAdvance = false
    }

    @After fun tearDown() = stopKoin()

    /** One display frame after another, with [bass] heard in each. */
    private fun frames(n: Int, bass: Float? = null, each: () -> Unit = {}) = repeat(n) {
        nowNs += 16_000_000
        if (bass != null) bus.publish(FloatArray(SpectrumBus.BANDS) { bass }, nowNs)
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        each()
    }

    private fun effect(active: () -> Boolean = { true }, around: @Composable (@Composable () -> Unit) -> Unit = { it() }) =
        compose.setContent { SonoraTheme { around { MusicMotionEffect(motion, active(), timing, 1f) { position } } } }

    @Test fun pulsesWithTheKickAndFollowsTheDrop() {
        effect()
        frames(5, bass = 0.3f)
        assertEquals(0f, motion.beat, 0f)
        frames(4, bass = 0.8f)
        assertTrue("${motion.beat}", motion.beat > 0.5f)
        assertTrue(motion.cardScale() > 1.01f)

        position = 58_000
        frames(40, bass = 0.3f)
        assertEquals(0.75f, motion.build, 0.01f)
        assertTrue("shrinks before the drop: ${motion.cardScale()}", motion.cardScale() < 0.99f)
        position = 60_050
        frames(1)
        assertEquals(50f, motion.burstMs, 0f)
        assertTrue("jumps when it lands: ${motion.cardScale()}", motion.cardScale() > 1.02f)
        position = 10_000 // a seek
        frames(60)
        assertEquals(-1f, motion.burstMs, 0f)
        assertEquals(1f, motion.cardScale(), 0.001f)
    }

    @Test fun comesToRestWhenPaused() {
        val playing = androidx.compose.runtime.mutableStateOf(true)
        effect({ playing.value })
        position = 59_500
        frames(30, bass = 0.8f)
        assertTrue(motion.build > 0.9f)
        playing.value = false
        frames(300)
        assertEquals(1f, motion.cardScale(), 0f)
        assertEquals(0f, glowAlpha(motion.beat, motion.bass, motion.build, motion.burstMs), 0f)
    }

    @Test fun reducedMotionAndBatterySaverKeepItStill() {
        position = 60_050
        effect { CompositionLocalProvider(LocalReduceMotion provides true, content = it) }
        frames(20, bass = 0.8f)
        assertEquals(1f, motion.cardScale(), 0f)
        assertTrue("nothing is analysed for it", !bus.hasConsumers)
    }

    @Test fun batterySaverKeepsItStill() {
        shadowOf(app.getSystemService(PowerManager::class.java)).setIsPowerSaveMode(true)
        position = 60_050
        effect()
        frames(20, bass = 0.8f)
        assertEquals(1f, motion.cardScale(), 0f)
        assertTrue(!bus.hasConsumers)
    }

    /** WCAG 2.3.1: a change of brightness by 10 % or more, more than three times a second, is a flash. */
    @Test fun theKickNeverChangesTheGlowAsMuchAsAFlash() {
        val kick = glowAlpha(1f, 0.6f, 0f, -1f) - glowAlpha(0f, 0.6f, 0f, -1f)
        assertTrue("$kick", kick in 0.01f..0.1f)
    }

    private fun show(style: NowPlayingStyle, on: Boolean = true) {
        runBlocking {
            GlobalContext.get().get<SettingsRepository>().run { setNowPlayingStyle(style); setMoveWithMusic(on) }
            GlobalContext.get().get<SongShapeRepository>().setDrop(song, 60_000, true)
        }
        playback.player.value = PlayerUiState(isConnected = true, currentSong = song, isPlaying = true, playWhenReady = true, durationMs = 180_000)
        compose.setContent { SonoraTheme { NowPlayingOverlay({}, {}, {}) } }
        repeat(60) { frames(1); Thread.sleep(5) } // settings and drops are read on other threads
    }

    private fun picture(name: String? = null): Bitmap = compose.onRoot().captureToImage().asAndroidBitmap().also { b ->
        val dir = System.getenv("MOTION_SHOTS") ?: return@also
        if (name != null) File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun different(a: Bitmap, b: Bitmap): Float {
        var n = 0
        var all = 0
        for (x in 0 until a.width step 7) for (y in 0 until a.height step 7) {
            all++
            val p = a.getPixel(x, y)
            val q = b.getPixel(x, y)
            if (abs((p and 255) - (q and 255)) + abs((p shr 8 and 255) - (q shr 8 and 255)) > 12) n++
        }
        return n.toFloat() / all
    }

    private fun drop(style: NowPlayingStyle, name: String = "$style") {
        position = 30_000
        show(style)
        val calm = picture("$name-0")
        position = 58_800
        frames(30)
        val build = picture("$name-1")
        position = 60_180
        frames(1)
        val burst = picture("$name-2")
        position = 60_500
        frames(1)
        picture("$name-3")
        assertTrue("$style builds up: ${different(calm, build)}", different(calm, build) > 0.01f)
        assertTrue("$style bursts: ${different(calm, burst)}", different(calm, burst) > 0.03f)
    }

    @Test fun aDropShowsOnModern() = drop(NowPlayingStyle.Modern)
    @Test fun aDropShowsOnVinyl() = drop(NowPlayingStyle.Vinyl)
    @Test fun aDropShowsOnMinimalist() = drop(NowPlayingStyle.Minimalist)
    @Test fun aDropShowsOnPoster() = drop(NowPlayingStyle.Poster)
    @Test fun aDropShowsOnCinema() = drop(NowPlayingStyle.Cinema)
    @Test fun aDropShowsOnGallery() = drop(NowPlayingStyle.Gallery)
    @Test fun aDropShowsOnMagazine() = drop(NowPlayingStyle.Magazine)
    @Test fun aDropShowsOnSpotlight() = drop(NowPlayingStyle.Spotlight)
    @Test fun aDropShowsOnSplitTone() = drop(NowPlayingStyle.SplitTone)
    @Test fun aDropShowsOnPolaroid() = drop(NowPlayingStyle.Polaroid)

    @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    @Test fun aDropShowsSideways() = drop(NowPlayingStyle.Poster, "Sideways")

    @Test fun switchedOffNothingMoves() {
        position = 60_180
        show(NowPlayingStyle.Gallery, on = false)
        assertTrue(!bus.hasConsumers)
    }
}

package de.yurtemre.sonora.ui.screens.nowplaying

import android.app.Application
import android.graphics.RenderNode
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.playback.SpectrumBus
import de.yurtemre.sonora.playback.api.PlayerUiState
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.shared.model.PlayerBackdrop
import de.yurtemre.sonora.shared.model.SeekbarStyle
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.testing.CompositionCounter
import de.yurtemre.sonora.testing.FakePlayback
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.components.DisplayPrefs
import de.yurtemre.sonora.ui.components.LocalDisplayPrefs
import de.yurtemre.sonora.ui.components.Visualizer
import de.yurtemre.sonora.ui.components.WavySeekBar
import de.yurtemre.sonora.ui.components.backdrop.AuroraDrift
import de.yurtemre.sonora.ui.components.backdrop.DEMO_COVER
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.navigation.NowPlayingSlotState
import de.yurtemre.sonora.ui.navigation.SonoraAppShell
import de.yurtemre.sonora.ui.navigation.rememberNowPlayingSlotState
import de.yurtemre.sonora.ui.theme.SonoraTheme
import de.yurtemre.sonora.ui.theme.ThemeColorSourceUi
import de.yurtemre.sonora.ui.theme.ThemeModeUi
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What Now Playing does while nothing on it moves. A frame counts as busy when an animation wrote a state in it: that
 * keeps the main thread (and mostly the screen) awake, seen or not. The clock is moved by hand.
 */
@OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NowPlayingFramesTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val song = testSong(1, "Now").copy(artworkPath = DEMO_COVER, seedColor = 0xFF2A9D8F.toInt())
    private val playback = FakePlayback(current = song)
    private val runs = CompositionCounter()

    @Before fun setUp() {
        startTestKoin(app, songs = listOf(song), playback = playback)
        compose.mainClock.autoAdvance = false
    }

    @After fun tearDown() {
        runs.close()
        stopKoin()
    }

    private fun play(on: Boolean) { playback.player.value = PlayerUiState(isConnected = true, currentSong = song, isPlaying = on, playWhenReady = on, durationMs = 180_000) }

    private fun settings(block: suspend SettingsRepository.() -> Unit) = runBlocking { GlobalContext.get().get<SettingsRepository>().block() }

    private fun frames(n: Int): Int {
        var busy = 0
        repeat(n) {
            compose.waitForIdle()
            Snapshot.sendApplyNotifications()
            var changed = false
            val handle = Snapshot.registerApplyObserver { _, _ -> changed = true }
            compose.mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            handle.dispose()
            if (changed) busy++
        }
        return busy
    }

    /** Settings and the library are read on other threads. */
    private fun until(what: String, done: () -> Boolean) {
        repeat(500) { if (done()) return else { frames(1); Thread.sleep(10) } }
        throw AssertionError("never happened: $what")
    }

    @Composable private fun FlatSeekbar(content: @Composable () -> Unit) =
        CompositionLocalProvider(LocalDisplayPrefs provides DisplayPrefs(seekbarStyle = SeekbarStyle.Flat), content = content)

    private fun overlay(style: NowPlayingStyle) {
        settings { setNowPlayingStyle(style); setPlayerBackdrop(PlayerBackdrop.Aurora) }
        compose.setContent { SonoraTheme { FlatSeekbar { NowPlayingOverlay({}, {}, {}) } } }
    }

    @Test fun aHiddenBackdropIsNotThere() {
        play(true)
        overlay(NowPlayingStyle.Poster)
        until("the style is read") { runs.of("CoverLayer") > 0 }
        runs.reset() // the default style is on screen until the settings are read
        frames(60)
        assertEquals("busy frames", 0, frames(60))
        assertEquals(0, runs.of("AuroraLayer"))
    }

    @Test fun auroraStandsStillWhilePaused() {
        play(false)
        overlay(NowPlayingStyle.Modern)
        until("the backdrop is read") { runs.of("AuroraLayer") > 0 }
        frames(60)
        val busy = frames(60)
        assertEquals("busy frames, paused", 0, busy)
        play(true)
        frames(5)
        assertEquals("busy frames, playing", 60, frames(60))
    }

    @Test fun auroraGoesOnFromWhereItWasPaused() {
        val phase = mutableFloatStateOf(1f)
        var running by mutableStateOf(true)
        compose.setContent { AuroraDrift(phase, running) }
        frames(30)
        val drifted = phase.floatValue
        assertTrue("$drifted", drifted > 1f)
        running = false
        frames(2)
        val paused = phase.floatValue
        frames(600)
        assertEquals("holds while paused", paused, phase.floatValue, 0f)
        running = true
        frames(10)
        // 22 s for one turn of 6.28: ten frames are about 0.05, not the ten seconds of the pause.
        assertTrue("${phase.floatValue - paused}", phase.floatValue - paused in 0.001f..0.1f)
    }

    @Test fun theWavySeekBarRestsWhilePaused() {
        var playing by mutableStateOf(true)
        compose.setContent { SonoraTheme { WavySeekBar(30_000, 180_000, playing, {}, style = SeekbarStyle.Wavy) } }
        frames(60)
        val waving = frames(60)
        playing = false
        frames(60)
        val busy = frames(60)
        assertEquals(60, waving)
        assertEquals(0, busy)
    }

    @Test fun nothingMovesBehindTheOpenPlayer() {
        play(true)
        lateinit var slot: NowPlayingSlotState
        compose.setContent {
            SonoraTheme {
                FlatSeekbar {
                    slot = rememberNowPlayingSlotState()
                    SonoraAppShell(WindowSizeClass.calculateFromSize(DpSize(411.dp, 891.dp)), LibraryTab.Songs, nowPlaying = slot)
                }
            }
        }
        until("the song is listed") { runs.of("EqualizerBars") > 0 }
        frames(60)
        val before = frames(60)
        slot.expanded = true
        frames(120)
        val busy = frames(60)
        assertTrue(before > 0)
        assertEquals(0, busy)
        slot.expanded = false
        frames(120)
        assertTrue(frames(60) > 0)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun theVisualizerRedrawsOnlyItself() {
        loadKoinModules(module { single { SpectrumBus() } })
        var draws = 0
        lateinit var view: View
        compose.setContent {
            SonoraTheme {
                view = LocalView.current
                Column(Modifier.graphicsLayer()) {
                    Box(Modifier.size(20.dp).drawBehind { draws++ })
                    Visualizer(isPlaying = true, live = true)
                }
            }
        }
        // The test view is never put on a screen, so it is asked to record its drawing after every frame.
        val node = RenderNode("test").apply { setPosition(0, 0, 400, 800) }
        fun record() { node.beginRecording().also { view.draw(it) }; node.endRecording() }
        fun frame() { frames(1); record() }
        repeat(30) { frame() }
        val first = draws
        repeat(60) { frame() }
        assertTrue(first > 0)
        assertEquals(0, draws - first)
    }

    @Test fun coverColorsFadeInAFewSteps() {
        var seed by mutableStateOf(Color(0xFFE5573B))
        var secondary by mutableStateOf(Color(0xFFB0B0B0))
        var compositions = 0
        val shown = mutableListOf<Color>()
        compose.setContent {
            SonoraTheme(ThemeColorSourceUi.AlbumArt, ThemeModeUi.Dark, seedColor = seed) {
                val under = listOf(Color.Black.toArgb())
                val s = secondary
                val scrims = remember(s) {
                    CoverScrims(Color.Black, Color.Black, s, s, under, 0.5f, 0.6f, 0.1f, 0.5f, false, false, false)
                }
                OnCoverTheme(true, scrims) {
                    val scheme = MaterialTheme.colorScheme
                    SideEffect { compositions++; shown += scheme.primary }
                }
            }
        }
        frames(60)
        compositions = 0
        seed = Color(0xFF2B4FD8)
        frames(60)
        val song = compositions
        compositions = 0
        secondary = Color(0xFFFFFFFF)
        frames(60)
        assertTrue("$song", song in 4..10)
        assertTrue("goes through colors in between", shown.distinct().size >= 4)
        assertTrue("$compositions", compositions in 4..10)
    }

    /** [counted] is read once per solve. */
    private class CountedList(private val list: List<Int>) : AbstractList<Int>() {
        var reads = 0
        override val size get() = list.size
        override fun get(index: Int): Int { if (index == 0) reads++; return list[index] }
    }

    @Test fun withoutACoverStyleNothingIsSolved() {
        val under = CountedList(listOf(0xFF101010.toInt()))
        compose.setContent { SonoraTheme { rememberPanelScrims(song, CoverMode.None, 400f, 800f, under) } }
        frames(5)
        assertEquals(0, under.reads)
    }
}

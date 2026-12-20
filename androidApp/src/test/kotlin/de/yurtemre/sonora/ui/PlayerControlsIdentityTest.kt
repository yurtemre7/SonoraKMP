package de.yurtemre.sonora.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.playback.api.PlayerUiState
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.testing.FakePlayback
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.screens.nowplaying.NowPlayingView
import de.yurtemre.sonora.ui.screens.nowplaying.PlayerActions
import de.yurtemre.sonora.ui.screens.nowplaying.PlayerView
import de.yurtemre.sonora.ui.theme.SonoraTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * D-119: the controls are one movable composition, so switching between the player and the Lyrics, Up next or
 * Related view (in every style, portrait and landscape) moves them instead of recreating them: a recreated seek bar
 * showed 0:00 for a frame and the controls faded in again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PlayerControlsIdentityTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before fun setUp() = startTestKoin(app, playback = FakePlayback(current = testSong(1, "Now")))
    @After fun tearDown() = stopKoin()

    private val actions = PlayerActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})

    @Test fun controlsKeepTheirIdentityAcrossViewsInEveryStyleAndOrientation() {
        val song = testSong(1, "Now")
        var style by mutableStateOf(NowPlayingStyle.Poster)
        var view by mutableStateOf(NowPlayingView.Player)
        var landscape by mutableStateOf(false)
        var immersive by mutableStateOf(false)
        var created = 0
        compose.setContent {
            SonoraTheme {
                val size = if (landscape) Modifier.size(800.dp, 400.dp) else Modifier.size(400.dp, 800.dp)
                Box(size) {
                    PlayerView(
                        song = song,
                        state = PlayerUiState(currentSong = song, durationMs = song.durationMs),
                        isFavorite = false,
                        immersive = immersive,
                        view = view,
                        onViewChange = { view = it },
                        actions = actions,
                        seekBar = {
                            remember { ++created }
                            Text("seek")
                        },
                        upNext = { Text("up next") },
                        lyrics = { Text("lyrics") },
                        related = { Text("related") },
                        style = style,
                    )
                }
            }
        }
        for (s in NowPlayingStyle.entries) for (l in listOf(false, true)) {
            compose.runOnIdle {
                style = s
                landscape = l
                view = NowPlayingView.Player
            }
            compose.waitForIdle()
            val before = created
            for (v in listOf(NowPlayingView.Lyrics, NowPlayingView.UpNext, NowPlayingView.Related, NowPlayingView.Player)) {
                compose.runOnIdle { view = v }
                compose.waitForIdle()
                assertEquals("$s landscape=$l -> $v", before, created)
            }
            // Immersive hides and shows the secondary row and the switcher without recreating the stack
            // (Spotlight's extras are on here: it just came back from a panel).
            for (i in listOf(true, false)) {
                compose.runOnIdle { immersive = i }
                compose.waitForIdle()
                assertEquals("$s landscape=$l immersive=$i", before, created)
            }
        }
        // The style and orientation switches above moved the same controls as well.
        assertEquals(1, created)
    }
}

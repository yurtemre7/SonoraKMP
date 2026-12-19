package de.yurtemre.sonora.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.playback.api.PlayerUiState
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The mini player's drags: left/right past the threshold skips (only where there is something to skip to), down past
 * the threshold closes, up hands the drag to the Now Playing slot. Swipes are slow (well under the fling speed), so
 * only the distance decides.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MiniPlayerDragTest {
    @get:Rule val compose = createComposeRule()

    private var next = 0
    private var previous = 0
    private var closes = 0
    private var opens = 0
    private val expandDeltas = mutableListOf<Float>()
    private val expandStops = mutableListOf<Float>()

    private val song = Song(id = 1, title = "Song", artist = "Artist", album = "Album", durationMs = 180_000, filePath = "/m/1.mp3")

    private fun content(hasNext: Boolean = true, hasPrevious: Boolean = true) = compose.setContent {
        SonoraTheme {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MiniPlayer(
                    state = PlayerUiState(isConnected = true, currentSong = song, hasNext = hasNext, hasPrevious = hasPrevious),
                    progress = { 0.3f },
                    onOpen = { opens++ },
                    onTogglePlay = {},
                    onNext = { next++ },
                    onPrevious = { previous++ },
                    onClose = { closes++ },
                    modifier = Modifier.testTag(MINI),
                    onExpandDrag = { expandDeltas += it },
                    onExpandDragStopped = { expandStops += it },
                )
            }
        }
    }

    /** A slow straight drag by [dx], [dy] dp from [start] (a point inside the song block). */
    private fun drag(dx: Float, dy: Float, start: TouchInjectionScope.() -> Offset = { Offset(width * 0.4f, centerY) }) =
        compose.onNodeWithTag(MINI).performTouchInput {
            val from = start()
            swipe(from, from + Offset(dx.dp.toPx(), dy.dp.toPx()), durationMillis = 1_000)
        }

    @Test fun swipingLeftSkipsToTheNextSong() {
        content()
        drag(-140f, 0f, start = { Offset(width * 0.6f, centerY) })
        compose.runOnIdle {
            assertEquals(1, next)
            assertEquals(0, previous)
            assertEquals(0, opens) // a drag is not a tap
        }
    }

    @Test fun swipingRightGoesToThePreviousSong() {
        content()
        drag(140f, 0f, start = { Offset(width * 0.1f, centerY) })
        compose.runOnIdle {
            assertEquals(1, previous)
            assertEquals(0, next)
        }
    }

    @Test fun aShortSwipeSnapsBackWithoutSkipping() {
        content()
        drag(-24f, 0f)
        drag(24f, 0f)
        compose.runOnIdle {
            assertEquals(0, next)
            assertEquals(0, previous)
        }
    }

    @Test fun noSkipTowardsASideWithNothingThere() {
        content(hasNext = false, hasPrevious = false)
        drag(-140f, 0f, start = { Offset(width * 0.6f, centerY) })
        drag(140f, 0f, start = { Offset(width * 0.1f, centerY) })
        compose.runOnIdle {
            assertEquals(0, next)
            assertEquals(0, previous)
        }
    }

    @Test fun draggingDownPastTheThresholdCloses() {
        content()
        drag(0f, 120f, start = { Offset(width * 0.4f, top + 4f) })
        compose.runOnIdle {
            assertEquals(1, closes)
            assertTrue(expandStops.isEmpty()) // it never started as an expand
        }
    }

    @Test fun aShortDragDownDoesNothing() {
        content()
        drag(0f, 24f, start = { Offset(width * 0.4f, top + 4f) })
        compose.runOnIdle {
            assertEquals(0, closes)
            assertTrue(expandStops.isEmpty())
            assertTrue(expandDeltas.isEmpty())
        }
    }

    @Test fun draggingUpHandsTheFingerToNowPlaying() {
        content()
        drag(0f, -120f, start = { Offset(width * 0.4f, bottom - 4f) })
        compose.runOnIdle {
            assertEquals(0, closes)
            assertTrue("deltas $expandDeltas", expandDeltas.isNotEmpty() && expandDeltas.all { it < 0f })
            assertTrue("sum ${expandDeltas.sum()}", expandDeltas.sum() < -50f) // moved up by a real distance
            assertEquals(1, expandStops.size)
        }
    }

    private companion object {
        const val MINI = "mini"
    }
}

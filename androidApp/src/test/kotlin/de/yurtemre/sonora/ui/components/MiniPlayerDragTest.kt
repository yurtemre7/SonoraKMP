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
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h640dp-mdpi")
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

    /**
     * A fast flick by [dx] dp: 48 dp in 32 ms is about 1500 dp/s, far over the 800 dp/s fling speed, while the travel
     * after the touch slop stays under the 56 dp threshold, so only the velocity can make it skip.
     */
    private fun fling(dx: Float, start: TouchInjectionScope.() -> Offset) =
        compose.onNodeWithTag(MINI).performTouchInput {
            val from = start()
            swipe(from, from + Offset(dx.dp.toPx(), 0f), durationMillis = 32)
        }

    @Test fun aShortFastFlingSkips() {
        content()
        fling(-48f) { Offset(width * 0.5f, centerY) }
        compose.runOnIdle { assertEquals(1, next) }
        fling(48f) { Offset(width * 0.1f, centerY) }
        compose.runOnIdle { assertEquals(1, previous) }
    }

    /** Left edge of the song title, which moves with the swipe offset. */
    private fun titleLeft(): Float = compose.onNodeWithText(song.title, useUnmergedTree = true).getBoundsInRoot().left.value

    @Test fun aShortSwipeFollowsTheFingerThenSnapsBackWithoutSkipping() {
        content()
        val rest = titleLeft()
        compose.onNodeWithTag(MINI).performTouchInput {
            down(Offset(width * 0.4f, centerY))
            moveBy(Offset(-12.dp.toPx(), 0f))
            moveBy(Offset(-12.dp.toPx(), 0f)) // 24 dp in all: past the touch slop, short of the threshold
        }
        assertTrue("held at ${titleLeft()} from $rest", titleLeft() < rest - 4f) // follows the finger while held
        compose.onNodeWithTag(MINI).performTouchInput { up() }
        compose.waitForIdle() // the spring back runs on the test clock
        assertEquals(rest, titleLeft(), 0.5f)
        compose.runOnIdle {
            assertEquals(0, next)
            assertEquals(0, previous)
        }
    }

    @Test fun noSkipTowardsASideWithNothingThereEvenWhenFlung() {
        content(hasNext = false, hasPrevious = false)
        drag(-140f, 0f, start = { Offset(width * 0.6f, centerY) }) // damped by the rubber band
        drag(140f, 0f, start = { Offset(width * 0.1f, centerY) })
        // flung fast: the velocity alone would skip (see aShortFastFlingSkips), so only the missing next/previous stops it
        fling(-48f) { Offset(width * 0.5f, centerY) }
        fling(48f) { Offset(width * 0.1f, centerY) }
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

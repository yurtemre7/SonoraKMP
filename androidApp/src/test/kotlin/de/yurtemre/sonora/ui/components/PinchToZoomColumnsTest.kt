package de.yurtemre.sonora.ui.components

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.shared.library.GridZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [pinchToZoomColumns] on a scrollable column: two-finger pinches report accumulated steps past the [GridZoom]
 * thresholds and are consumed; one finger scrolls and taps as if the modifier were not there.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h640dp-mdpi")
class PinchToZoomColumnsTest {
    @get:Rule val compose = createComposeRule()

    private val steps = mutableListOf<Float>()
    private var clicks = 0
    private lateinit var scroll: ScrollState

    private fun content() = compose.setContent {
        scroll = rememberScrollState()
        Box(Modifier.fillMaxSize().testTag(ZOOM).pinchToZoomColumns { steps += it }) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Box(Modifier.fillMaxWidth().height(48.dp).testTag(ROW).clickable { clicks++ })
                Box(Modifier.fillMaxWidth().height(4_000.dp))
            }
        }
    }

    /** Two fingers on a horizontal line through the centre, [from] and [to] apart (fractions of the width). */
    private fun pinchApart(from: Float, to: Float, rise: Float = 0f) =
        compose.onNodeWithTag(ZOOM).performTouchInput {
            val c = center
            pinch(
                start0 = c - Offset(width * from / 2, 0f), end0 = c - Offset(width * to / 2, rise),
                start1 = c + Offset(width * from / 2, 0f), end1 = c + Offset(width * to / 2, -rise),
                durationMillis = 400,
            )
        }

    @Test fun spreadingStepsTowardsFewerColumnsMoreThanOnce() {
        content()
        pinchApart(0.1f, 0.9f) // nine times apart: several steps in one gesture
        compose.runOnIdle {
            assertTrue("steps $steps", steps.size >= 2)
            assertTrue("steps $steps", steps.all { it >= GridZoom.ZOOM_IN_THRESHOLD })
        }
    }

    @Test fun pinchingInStepsTowardsMoreColumns() {
        content()
        pinchApart(0.9f, 0.1f)
        compose.runOnIdle {
            assertTrue("steps $steps", steps.isNotEmpty())
            assertTrue("steps $steps", steps.all { it <= GridZoom.ZOOM_OUT_THRESHOLD })
        }
    }

    @Test fun aSmallPinchInsideTheDeadZoneDoesNotStep() {
        content()
        pinchApart(0.5f, 0.55f) // 1.1x
        compose.runOnIdle { assertEquals(emptyList<Float>(), steps) }
    }

    @Test fun aPinchIsConsumedSoTheListUnderItDoesNotScroll() {
        content()
        pinchApart(0.2f, 0.8f, rise = 150f) // both fingers also travel upwards
        compose.runOnIdle {
            assertTrue(steps.isNotEmpty())
            assertEquals(0, scroll.value)
        }
    }

    @Test fun oneFingerScrollsTheListAndNeverSteps() {
        content()
        compose.onNodeWithTag(ZOOM).performTouchInput { swipeUp() }
        compose.runOnIdle {
            assertTrue(scroll.value > 0)
            assertEquals(emptyList<Float>(), steps)
        }
    }

    @Test fun tapsStillReachTheRows() {
        content()
        compose.onNodeWithTag(ROW).performClick()
        compose.runOnIdle {
            assertEquals(1, clicks)
            assertEquals(emptyList<Float>(), steps)
        }
    }

    private companion object {
        const val ZOOM = "zoom"
        const val ROW = "row"
    }
}

package de.yurtemre.sonora.ui.components

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.testing.CompositionCounter
import de.yurtemre.sonora.ui.theme.SonoraTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Dragging the [FastScroller] thumb track: the list jumps with the finger, the section bubble shows only while
 * dragging, and the track reports the section it is on. The scroller appears once the list scrolls, so each test
 * scrolls first (its hide delay runs on the test clock, which waiting for idle does not skip). The screen is pinned
 * (360 x 640 dp, mdpi) so the track length and the item the list can scroll to do not depend on Robolectric defaults.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h640dp-mdpi")
class FastScrollerDragTest {
    @get:Rule val compose = createComposeRule()
    private val res = ApplicationProvider.getApplicationContext<Application>().resources
    private lateinit var list: LazyListState
    private var tapped = 0

    private val labels = listOf("Section A", "Section B", "Section C", "Section D")
    private val starts = listOf(0, 25, 50, 75)

    private fun showScroller() {
        compose.setContent {
            SonoraTheme {
                list = rememberLazyListState()
                Box(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.fillMaxSize().testTag(LIST), state = list) {
                        items(100) { Text("Row $it", Modifier.fillMaxWidth().height(40.dp).clickable { tapped++ }) }
                    }
                    FastScroller(list, labels, starts, Modifier.align(Alignment.TopEnd))
                }
            }
        }
        compose.onNodeWithTag(LIST).performTouchInput { swipeUp(durationMillis = 600) }
        compose.waitForIdle()
        scroller().assertExists()
    }

    /** The middle of the thumb, which stands where the list is. */
    private fun androidx.compose.ui.test.TouchInjectionScope.thumb(): Offset {
        val size = 48.dp.toPx()
        return Offset(centerX, size / 2 + (height - size) * list.firstVisibleItemIndex / 99f)
    }

    private fun scroller() = compose.onNodeWithContentDescription(res.getString(R.string.home2_index_label))

    @Test fun draggingToTheBottomJumpsToTheEndAndShowsTheLastSection() {
        showScroller()
        scroller().performTouchInput {
            down(thumb())
            moveTo(Offset(centerX, centerY))
            moveTo(Offset(centerX, bottom - 4f))
        }
        compose.onNodeWithText("Section D").assertExists() // the bubble, while the finger is down
        scroller().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Section D"))
        scroller().performTouchInput { up() }
        compose.runOnIdle { assertTrue("first visible ${list.firstVisibleItemIndex}", list.firstVisibleItemIndex >= 75) }
        compose.onNodeWithText("Section D").assertDoesNotExist() // bubble gone after release
    }

    @Test fun draggingBackToTheTopReturnsToTheStart() {
        showScroller()
        compose.runOnIdle { runBlocking { list.scrollToItem(80) } }
        scroller().performTouchInput {
            down(thumb())
            moveTo(Offset(centerX, centerY))
            moveTo(Offset(centerX, top))
            up()
        }
        compose.runOnIdle { assertEquals(0, list.firstVisibleItemIndex) }
    }

    @Test fun draggingPartWayLandsOnTheMatchingItemAndSection() {
        showScroller()
        scroller().performTouchInput {
            // the thumb's centre follows the finger over the track (the height minus the 48 dp thumb)
            val thumb = 48.dp.toPx()
            val y = thumb / 2 + (height - thumb) * 0.6f
            down(thumb())
            moveTo(thumb() + Offset(0f, 40f))
            moveTo(Offset(centerX, y))
        }
        compose.runOnIdle { assertEquals(59, list.firstVisibleItemIndex) } // round(0.6 * 99)
        scroller().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Section C"))
        compose.onNodeWithText("Section C").assertExists()
        compose.onNodeWithText("Section B").assertDoesNotExist()
        scroller().performTouchInput { up() }
    }

    // App review U-8
    @Test fun aSwipeBesideTheThumbScrollsTheListAsAnywhereElse() {
        showScroller()
        val before = list.firstVisibleItemIndex
        scroller().performTouchInput {
            down(Offset(centerX, bottom - 40f))
            moveTo(Offset(centerX, bottom - 100f))
            moveTo(Offset(centerX, bottom - 160f))
        }
        compose.runOnIdle { assertTrue("from $before to ${list.firstVisibleItemIndex}", list.firstVisibleItemIndex in before..before + 5) }
        scroller().performTouchInput { up() }
    }

    @Test fun aRowUnderTheTrackCanStillBeTapped() {
        showScroller()
        scroller().performTouchInput { click(Offset(centerX, bottom - 40f)) }
        compose.runOnIdle { assertEquals(1, tapped) }
    }

    @Test fun scrollingInsideASectionDoesNotRecomposeTheScroller() {
        showScroller()
        compose.runOnIdle { runBlocking { list.scrollToItem(30) } }
        compose.waitForIdle()
        CompositionCounter().use { runs ->
            repeat(20) { // half a row each: ten rows, all of section B
                compose.runOnIdle { list.dispatchRawDelta(20f) }
                compose.waitForIdle()
            }
            assertEquals(40, list.firstVisibleItemIndex)
            assertEquals(0, runs.of("FastScrollerImpl"))
        }
    }

    private companion object {
        const val LIST = "list"
    }
}

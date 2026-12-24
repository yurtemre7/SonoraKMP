package de.yurtemre.sonora.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.testing.FakePlayback
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.navigation.DrivingMode
import de.yurtemre.sonora.ui.navigation.Library
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.navigation.NowPlayingSlotState
import de.yurtemre.sonora.ui.navigation.SonoraAppShell
import de.yurtemre.sonora.ui.navigation.labelRes
import de.yurtemre.sonora.ui.navigation.rememberNowPlayingSlotState
import de.yurtemre.sonora.ui.theme.SonoraTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A large phone held sideways is as wide as a tablet but far too low for its two panes. */
@OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SidewaysPhoneTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var stack: NavBackStack<NavKey>
    private lateinit var slot: NowPlayingSlotState

    @Before fun setUp() = startTestKoin(
        app, songs = (1L..8L).map { testSong(it, "Song $it") }, playback = FakePlayback(current = testSong(1, "Song 1")),
    )
    @After fun tearDown() = stopKoin()

    private fun show(change: () -> Unit) {
        val size = app.resources.configuration.run { DpSize(screenWidthDp.dp, screenHeightDp.dp) }
        compose.setContent {
            SonoraTheme {
                stack = rememberNavBackStack(Library)
                slot = rememberNowPlayingSlotState()
                SonoraAppShell(WindowSizeClass.calculateFromSize(size), LibraryTab.entries.first(), backStack = stack, nowPlaying = slot)
            }
        }
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { change() }
        // Hands the change to Compose. Without it, the frames below may pass before the screen knows of it.
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(3_000)
    }

    private fun bounds(node: androidx.compose.ui.test.SemanticsNodeInteraction): DpRect {
        val n = node.fetchSemanticsNode()
        return with(Density(n.layoutInfo.density.density)) {
            n.boundsInRoot.run { DpRect(left.toDp(), top.toDp(), right.toDp(), bottom.toDp()) }
        }
    }

    /** All nodes named [label] with a usable size on screen. */
    private fun assertUsable(label: Int) {
        val text = app.getString(label)
        val nodes = compose.onAllNodes(hasContentDescription(text) and hasClickAction())
        val sizes = nodes.fetchSemanticsNodes().indices.map { bounds(nodes[it]) }
        assertTrue("$text is not usable: $sizes", sizes.any { it.width >= 40.dp && it.height >= 40.dp })
    }

    private fun assertPlayerControls() {
        assertUsable(R.string.np_previous)
        assertUsable(R.string.miniplayer_play)
        assertUsable(R.string.np_next)
    }

    @Test @Config(qualifiers = "w952dp-h427dp-land-xhdpi") fun nowPlayingHasItsControlsOnALargePhone() {
        show { slot.expanded = true }
        assertPlayerControls()
    }

    @Test @Config(qualifiers = "w800dp-h360dp-land-xhdpi") fun nowPlayingHasItsControlsOnASmallPhone() {
        show { slot.expanded = true }
        assertPlayerControls()
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi") fun nowPlayingHasItsControlsOnATablet() {
        show { slot.expanded = true }
        assertPlayerControls()
    }

    private fun assertDrivingModeFillsTheWindow() {
        show { stack.add(DrivingMode) }
        val window = bounds(compose.onRoot())
        val chip = bounds(compose.onNodeWithText(app.getString(R.string.driving_mode_keep_screen_on)))
        assertTrue("starts at ${chip.left} of ${window.width}", chip.left < 60.dp)
        val tabs = LibraryTab.entries.sumOf { compose.onAllNodes(androidx.compose.ui.test.hasText(app.getString(it.labelRes))).fetchSemanticsNodes().size }
        assertEquals("navigation is still reachable behind Driving mode", 0, tabs)
    }

    @Test @Config(qualifiers = "w952dp-h427dp-land-xhdpi") fun drivingModeFillsALargePhone() = assertDrivingModeFillsTheWindow()
    @Test @Config(qualifiers = "w800dp-h360dp-land-xhdpi") fun drivingModeFillsASmallPhone() = assertDrivingModeFillsTheWindow()
    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi") fun drivingModeFillsATablet() = assertDrivingModeFillsTheWindow()

    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi") fun backLeavesDrivingMode() {
        show { stack.add(DrivingMode) }
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals(listOf<NavKey>(Library), stack.toList())
    }
}

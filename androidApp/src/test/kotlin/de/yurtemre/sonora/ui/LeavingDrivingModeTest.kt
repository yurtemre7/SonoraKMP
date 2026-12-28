package de.yurtemre.sonora.ui

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.testing.FakePlayback
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.navigation.DrivingMode
import de.yurtemre.sonora.ui.navigation.Favorites
import de.yurtemre.sonora.ui.navigation.Library
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.navigation.NowPlayingSlotState
import de.yurtemre.sonora.ui.navigation.SonoraAppShell
import de.yurtemre.sonora.ui.navigation.rememberNowPlayingSlotState
import de.yurtemre.sonora.ui.theme.SonoraTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val PHONE = "w411dp-h891dp-xhdpi"
private const val SIDEWAYS = "w891dp-h411dp-land-xhdpi"
private const val TABLET = "w1280dp-h800dp-land-xhdpi"

/** Driving mode opened from Now Playing leads back to Now Playing; opened from elsewhere it leads back there. */
@OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = PHONE)
class LeavingDrivingModeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var stack: NavBackStack<NavKey>
    private lateinit var slot: NowPlayingSlotState

    @Before fun setUp() = startTestKoin(
        app, songs = (1L..8L).map { testSong(it, "Song $it") }, playback = FakePlayback(current = testSong(1, "Song 1")),
    )
    @After fun tearDown() = stopKoin()

    private fun ComponentActivity.setShell() {
        val size = app.resources.configuration.run { DpSize(screenWidthDp.dp, screenHeightDp.dp) }
        setContent {
            SonoraTheme {
                stack = rememberNavBackStack(Library)
                slot = rememberNowPlayingSlotState()
                SonoraAppShell(WindowSizeClass.calculateFromSize(size), LibraryTab.entries.first(), backStack = stack, nowPlaying = slot)
            }
        }
    }

    private fun show() {
        compose.mainClock.autoAdvance = false
        compose.activityRule.scenario.onActivity { it.setShell() }
        settle()
    }

    /** Android closes the screen and opens it again in the other direction; the content is set while it is created. */
    private fun turn(to: String) {
        RuntimeEnvironment.setQualifiers(to)
        val showOnCreate = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = (activity as ComponentActivity).setShell()
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }
        app.registerActivityLifecycleCallbacks(showOnCreate)
        try { compose.activityRule.scenario.recreate() } finally { app.unregisterActivityLifecycleCallbacks(showOnCreate) }
        settle()
    }

    private fun settle() = repeat(6) {
        compose.mainClock.advanceTimeBy(300)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun nodes(label: Int) = compose.onAllNodes(hasContentDescription(app.getString(label)) and hasClickAction())
    private fun tap(label: Int) { nodes(label)[0].performClick(); settle() }
    private fun back() { compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }; settle() }

    private val upNext get() = hasText(app.getString(R.string.np_view_up_next)) and isToggleable()
    private fun upNextIsOpen() = compose.onAllNodes(upNext and isOn()).fetchSemanticsNodes().isNotEmpty()

    private fun openDrivingModeFromTheMenu() {
        // On a tablet the library beside the player has such a button too; the player comes last.
        nodes(R.string.cd_more_options).onLast().performClick()
        settle()
        compose.onAllNodes(hasText(app.getString(R.string.driving_mode_open)))[0].performClick()
        settle()
    }

    private fun openFromNowPlaying() {
        show()
        compose.runOnUiThread { stack.add(Favorites); slot.expanded = true }
        settle()
        openDrivingModeFromTheMenu()
        assertEquals(listOf(Library, Favorites, DrivingMode), stack.toList())
        assertDrivingModeAlone()
    }

    private fun assertDrivingModeAlone() {
        assertEquals("Driving mode", 1, nodes(R.string.driving_mode_exit).fetchSemanticsNodes().size)
        assertEquals("Now Playing behind it", 0, nodes(R.string.np_collapse).fetchSemanticsNodes().size)
    }

    private fun assertOnNowPlaying() {
        assertEquals(listOf(Library, Favorites), stack.toList())
        assertTrue("Now Playing was closed", slot.expanded)
        assertEquals("Now Playing", 1, nodes(R.string.np_collapse).fetchSemanticsNodes().size)
        assertEquals("Driving mode", 0, nodes(R.string.driving_mode_exit).fetchSemanticsNodes().size)
    }

    private fun closeButtonLeadsBack() {
        openFromNowPlaying()
        tap(R.string.driving_mode_exit)
        assertOnNowPlaying()
        // The next back closes the player as always.
        back()
        assertFalse(slot.expanded)
        assertEquals(listOf(Library, Favorites), stack.toList())
    }

    private fun backLeadsBack() {
        openFromNowPlaying()
        back()
        assertOnNowPlaying()
    }

    @Test fun closeButtonOnAPhone() = closeButtonLeadsBack()
    @Test @Config(qualifiers = SIDEWAYS) fun closeButtonSideways() = closeButtonLeadsBack()
    @Test @Config(qualifiers = TABLET) fun closeButtonOnATablet() = closeButtonLeadsBack()
    @Test fun backOnAPhone() = backLeadsBack()
    @Test @Config(qualifiers = SIDEWAYS) fun backSideways() = backLeadsBack()
    @Test @Config(qualifiers = TABLET) fun backOnATablet() = backLeadsBack()

    @Test fun turningThePhoneInDrivingModeKeepsTheWayBack() {
        openFromNowPlaying()
        turn(SIDEWAYS)
        assertDrivingModeAlone()
        back()
        assertOnNowPlaying()
    }

    @Test fun theViewOpenInNowPlayingStays() {
        show()
        compose.runOnUiThread { slot.expanded = true }
        settle()
        compose.onAllNodes(upNext)[0].performClick()
        settle()
        assertTrue("Up next is open", upNextIsOpen())
        openDrivingModeFromTheMenu()
        tap(R.string.driving_mode_exit)
        assertTrue("Up next was closed", upNextIsOpen())
    }

    @Test fun openedElsewhereItLeadsBackThere() {
        show()
        compose.runOnUiThread { stack.add(DrivingMode) }
        settle()
        assertDrivingModeAlone()
        tap(R.string.driving_mode_exit)
        assertEquals(listOf<NavKey>(Library), stack.toList())
        assertFalse(slot.expanded)
    }

    @Test fun aSecondTapOnCloseLeavesNothingElse() {
        openFromNowPlaying()
        val close = nodes(R.string.driving_mode_exit)[0]
        close.performClick()
        compose.mainClock.advanceTimeByFrame()
        if (nodes(R.string.driving_mode_exit).fetchSemanticsNodes().isNotEmpty()) close.performClick()
        settle()
        assertOnNowPlaying()
    }
}

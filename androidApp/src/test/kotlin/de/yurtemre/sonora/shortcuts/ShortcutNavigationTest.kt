package de.yurtemre.sonora.shortcuts

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.model.Song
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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Where each app shortcut leads, from a fresh start and from deep inside the open app. */
@OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class ShortcutNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val shuffled = mutableListOf<List<Song>>()
    private val playback = object : PlaybackConnection by FakePlayback(current = testSong(1, "Song 1")) {
        override fun playShuffled(list: List<Song>, playlistId: String?) { shuffled += list }
    }
    private lateinit var stack: NavBackStack<NavKey>
    private lateinit var slot: NowPlayingSlotState
    private var action by mutableStateOf<LaunchAction?>(null)

    @Before fun setUp() = startTestKoin(app, songs = (1L..8L).map { testSong(it, "Song $it") }, playback = playback)
    @After fun tearDown() = stopKoin()

    private fun show(startOnHome: Boolean = true) {
        compose.setContent {
            SonoraTheme {
                stack = rememberNavBackStack(Library)
                slot = rememberNowPlayingSlotState()
                SonoraAppShell(
                    WindowSizeClass.calculateFromSize(DpSize(411.dp, 891.dp)), LibraryTab.entries.first(), startOnHome = startOnHome,
                    backStack = stack, nowPlaying = slot, launchAction = action, onLaunchActionDone = { action = null },
                )
            }
        }
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(2_000)
    }

    private fun settle() = repeat(10) {
        compose.mainClock.advanceTimeBy(300)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(20)
    }

    private fun open(a: LaunchAction) {
        compose.runOnUiThread { action = a }
        settle()
        assertNull("the shortcut is followed once", action)
    }

    private fun searchFields() = compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size

    @Test fun searchOpensOnAFreshStart() {
        action = LaunchAction.Search
        show()
        settle()
        assertEquals(1, searchFields())
    }

    @Test fun searchOpensFromTheLibraryAndOtherScreens() {
        show(startOnHome = false)
        compose.runOnUiThread { stack.add(Favorites); slot.expanded = true }
        compose.mainClock.advanceTimeBy(1_000)
        open(LaunchAction.Search)
        assertEquals(listOf<NavKey>(Library), stack.toList())
        assertFalse(slot.expanded)
        assertEquals(1, searchFields())
    }

    @Test fun favoritesOpensOnceAboveTheLibrary() {
        show()
        compose.runOnUiThread { slot.expanded = true }
        open(LaunchAction.Favorites)
        open(LaunchAction.Favorites)
        assertEquals(listOf(Library, Favorites), stack.toList())
        assertFalse(slot.expanded)
    }

    @Test fun drivingModeOpensOnce() {
        show()
        open(LaunchAction.DrivingMode)
        open(LaunchAction.DrivingMode)
        assertEquals(listOf(Library, DrivingMode), stack.toList())
    }

    @Test fun shuffleAllPlaysTheLibraryAndKeepsTheScreen() {
        show()
        compose.runOnUiThread { stack.add(Favorites) }
        open(LaunchAction.ShuffleAll)
        assertEquals(listOf(8), shuffled.map { it.size })
        assertEquals(listOf(Library, Favorites), stack.toList())
    }
}

package de.yurtemre.sonora.ui

import android.app.Application
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.HomeStyle
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.testing.FakePlayback
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.navigation.Library
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.navigation.Settings
import de.yurtemre.sonora.ui.navigation.SonoraAppShell
import de.yurtemre.sonora.ui.screens.home.HomeSearchRequest
import de.yurtemre.sonora.ui.theme.SonoraTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The keyboard belongs to the search on top of Home. While it slides away, nothing on Home itself may move. */
@OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h876dp-port-xhdpi")
class HomeKeyboardTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var stack: NavBackStack<NavKey>
    private val px = app.resources.displayMetrics.density
    private val keyboardTop get() = (876 - KEYBOARD) * px

    @After fun tearDown() = stopKoin()

    private fun show(style: HomeStyle, playing: Boolean) {
        val songs = (1L..40L).map { testSong(it, "Song $it") }
        startTestKoin(app, songs = songs, playback = if (playing) FakePlayback(current = songs.first()) else FakePlayback())
        runBlocking { GlobalContext.get().get<SettingsRepository>().setHomeStyle(style) }
        val size = app.resources.configuration.run { DpSize(screenWidthDp.dp, screenHeightDp.dp) }
        compose.setContent {
            SonoraTheme {
                stack = rememberNavBackStack(Library)
                SonoraAppShell(WindowSizeClass.calculateFromSize(size), LibraryTab.entries.first(), backStack = stack, startOnHome = true)
            }
        }
        compose.mainClock.autoAdvance = false
        keyboard(0)
        compose.waitUntil(10_000) { settle(); compose.onAllNodes(shuffleAll).fetchSemanticsNodes().isNotEmpty() }
    }

    private val shuffleAll get() = hasContentDescription(app.getString(R.string.home_card_shuffle_all_cd)) and hasClickAction()

    private fun settle() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    private fun keyboard(height: Int) {
        compose.runOnUiThread {
            val view = compose.activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, (32 * px).toInt(), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, (24 * px).toInt()))
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, (height * px).toInt()))
                .setVisible(WindowInsetsCompat.Type.ime(), height > 0)
                .build()
            ViewCompat.dispatchApplyWindowInsets(view, insets)
        }
        settle()
    }

    private fun SemanticsNodeInteraction.place() = fetchSemanticsNode().boundsInRoot

    private fun assertHomeStays(playing: Boolean, style: HomeStyle) {
        show(style, playing)
        val before = compose.onNode(shuffleAll).place()
        // All the way up, then two moments of its way down.
        for (height in listOf(KEYBOARD, 200, 60)) {
            keyboard(height)
            assertEquals("$style, keyboard at $height dp", before, compose.onNode(shuffleAll).place())
        }
    }

    @Test fun cardsStayWithASong() = assertHomeStays(true, HomeStyle.Cards)
    @Test fun cardsStayWithoutASong() = assertHomeStays(false, HomeStyle.Cards)
    @Test fun shelfStaysWithASong() = assertHomeStays(true, HomeStyle.Shelf)
    @Test fun pageStaysWithASong() = assertHomeStays(true, HomeStyle.Page)
    @Test fun dayStaysWithASong() = assertHomeStays(true, HomeStyle.Day)
    @Test fun jukeboxStaysWithASong() = assertHomeStays(true, HomeStyle.Jukebox)

    @Test fun searchResultsEndAtTheKeyboard() {
        show(HomeStyle.Cards, playing = true)
        compose.runOnUiThread { HomeSearchRequest.send() }
        settle()
        keyboard(KEYBOARD)
        compose.waitUntil(10_000) { settle(); compose.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().size > 1 }
        assertEquals(keyboardTop, compose.onAllNodes(hasScrollToIndexAction()).onLast().place().bottom, 2f)
    }

    /** Pages with a text field in a list have no room of their own for the keyboard. */
    @Test fun otherPagesStillMakeRoomForTheKeyboard() {
        show(HomeStyle.Cards, playing = true)
        compose.runOnUiThread { stack.add(Settings) }
        settle()
        keyboard(KEYBOARD)
        val bottom = compose.onAllNodes(hasScrollToIndexAction()).onLast().place().bottom
        assertTrue("the page ends at $bottom, the keyboard starts at $keyboardTop", bottom <= keyboardTop)
    }

    private companion object { const val KEYBOARD = 340 }
}

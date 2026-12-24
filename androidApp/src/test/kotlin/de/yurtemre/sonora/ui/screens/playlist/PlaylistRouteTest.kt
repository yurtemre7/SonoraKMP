package de.yurtemre.sonora.ui.screens.playlist

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.SongSwipeAction
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.components.DisplayPrefs
import de.yurtemre.sonora.ui.components.LocalDisplayPrefs
import de.yurtemre.sonora.ui.theme.SonoraTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.koin.java.KoinJavaComponent.get
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Editing a playlist on its screen changes only the row that was edited, also with hidden and repeated songs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h1600dp")
class PlaylistRouteTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val playlists: PlaylistRepository get() = get(PlaylistRepository::class.java)
    private lateinit var id: String

    /** Song 9 is not in the library the screen sees, like a hidden song. */
    @Before fun setUp() = startTestKoin(app, songs = listOf(testSong(1, "One"), testSong(2, "Two"), testSong(5, "Twice")))
    @After fun tearDown() = stopKoin()

    private fun open(vararg songIds: Long, prefs: DisplayPrefs = DisplayPrefs()) {
        id = runBlocking { playlists.createFromQueue("Mix", songIds.toList()).id }
        compose.setContent { SonoraTheme { CompositionLocalProvider(LocalDisplayPrefs provides prefs) { PlaylistRoute(id, onBack = {}) } } }
        compose.waitUntil(10_000) { compose.onAllRows().isNotEmpty() }
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllRows() =
        onAllNodes(hasContentDescription("Artist", substring = true)).fetchSemanticsNodes()

    private fun row(title: String, copy: Int = 0): SemanticsNodeInteraction =
        compose.onAllNodes(hasContentDescription(title, substring = true) and hasContentDescription("Artist", substring = true))[copy]

    private fun stored() = runBlocking { playlists.playlist(id).first()!!.songIds }

    private fun assertStored(vararg expected: Long) {
        // Not compose.waitUntil: it moves the screen's clock on, and a slow write would outlast the message with Undo.
        val deadline = System.nanoTime() + 10_000_000_000
        while (stored() != expected.toList() && System.nanoTime() < deadline) {
            compose.waitForIdle()
            Thread.sleep(10)
        }
        // Long enough for a second, unwanted edit to show up.
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals(expected.toList(), stored())
    }

    private fun rowAction(node: SemanticsNodeInteraction, label: Int) {
        val action = node.fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == app.getString(label) }
        compose.runOnIdle { action.action() }
    }

    @Test fun movingASongKeepsHiddenOnes() {
        open(1, 9, 2, 5)
        rowAction(row("Twice"), R.string.playlist_detail_move_up)
        assertStored(1, 9, 5, 2)
    }

    @Test fun swipingOneCopyAwayKeepsTheOtherAndUndoPutsItBack() {
        open(5, 1, 9, 5)
        row("Twice").performTouchInput { swipeLeft() }
        assertStored(1, 9, 5)
        compose.onNodeWithText(app.getString(R.string.playlist_detail_undo)).performClick()
        assertStored(5, 1, 9, 5)
        compose.waitUntil(5_000) { compose.onAllRows().size == 3 }
    }

    @Test fun removingBothCopiesInARowRemovesBoth() {
        open(5, 5, 1)
        rowAction(row("Twice"), R.string.playlist_detail_remove)
        rowAction(row("Twice"), R.string.playlist_detail_remove)
        assertStored(1)
    }

    @Test fun selectingOneCopyRemovesOnlyThatOne() {
        open(5, 1, 5, 2)
        row("Twice", copy = 1).performTouchInput { longClick() }
        select()
        row("Two").performClick()
        compose.onNodeWithText(app.resources.getQuantityString(R.plurals.selection_count, 2, 2)).assertExists()
        compose.onNodeWithContentDescription(app.getString(R.string.playlist_detail_remove)).performClick()
        assertStored(5, 1)
        compose.onNodeWithText(app.getString(R.string.playlist_detail_undo)).performClick()
        assertStored(5, 1, 5, 2)
    }

    @Test fun songMenuRemovesTheCopyItWasOpenedFor() {
        open(5, 1, 5, 2)
        row("Twice", copy = 1).performTouchInput { longClick() }
        val label = app.getString(R.string.playlist_detail_remove)
        compose.scrollMenuTo(label)
        compose.onNodeWithText(label).performClick()
        assertStored(5, 1, 2)
    }

    /** Swipe right = Off (Settings): there is no action to show, and swiping right does nothing. */
    @Test fun worksWithSwipeRightTurnedOff() {
        open(1, 2, prefs = DisplayPrefs(swipeRightAction = SongSwipeAction.Off))
        row("One").performTouchInput { swipeRight() }
        assertStored(1, 2)
        row("One").assertIsDisplayed()
        rowAction(row("One"), R.string.playlist_detail_remove)
        assertStored(2)
    }

    /** Picks "Select" in the open song menu. */
    private fun select() {
        val label = app.getString(R.string.home2_select)
        compose.scrollMenuTo(label)
        compose.onNodeWithText(label).performClick()
        compose.waitForIdle()
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.scrollMenuTo(text: String) {
        waitForIdle()
        if (onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isEmpty()) {
            onAllNodes(hasScrollToNodeAction())[1].performScrollToNode(androidx.compose.ui.test.hasText(text))
        }
    }
}

package de.yurtemre.sonora.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.components.MultiSelectActionBar
import de.yurtemre.sonora.ui.components.SelectionState
import de.yurtemre.sonora.ui.screens.folders.FileSelectionBar
import de.yurtemre.sonora.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every action of the selection bars stays reachable, at full button size, on narrow phones and with larger text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w700dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SelectionBarWidthTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val ids = (1L..128L).toSet()
    private var edited: Set<Long>? = null
    private var moved = false

    private fun show(widthDp: Int, fontScale: Float, bar: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
            SonoraTheme { Box(Modifier.width(widthDp.dp)) { bar() } }
        }
    }

    private fun showSongs(widthDp: Int, fontScale: Float = 1f) = show(widthDp, fontScale) {
        MultiSelectActionBar(
            selection = SelectionState(ids), allIds = { ids }, snackbarHostState = SnackbarHostState(),
            onPlayNext = { true }, onAddToQueue = { true }, onAddToPlaylist = {}, allFavorite = false,
            onFavoriteToggle = { _, _ -> }, shareItems = { emptyList() }, onEditTags = { edited = it },
        )
    }

    /** Opens the overflow menu if there is one; every label is then a full-size button or a menu row inside [widthDp]. */
    private fun assertAllReachable(widthDp: Int, labels: List<Int>) {
        val more = compose.onAllNodes(hasContentDescription(app.getString(R.string.cd_more_options)))
        if (more.fetchSemanticsNodes().isNotEmpty()) more[0].performClick()
        compose.waitForIdle()
        labels.map(app::getString).forEach { label ->
            val inMenu = compose.onAllNodes(hasText(label)).fetchSemanticsNodes().isNotEmpty()
            if (!inMenu) {
                val b = compose.onNodeWithContentDescription(label).getUnclippedBoundsInRoot()
                assertTrue("$label is ${b.width} wide at $widthDp dp", b.width >= 40.dp)
                assertTrue("$label ends at ${b.right} of $widthDp dp", b.right <= widthDp.dp)
            }
        }
    }

    private val songActions = listOf(
        R.string.selection_close, R.string.selection_select_all, R.string.selection_play_next, R.string.selection_add_to_queue,
        R.string.selection_add_to_playlist, R.string.selection_favorite, R.string.selection_share, R.string.tag_edit_action,
    )
    private val fileActions = listOf(
        R.string.selection_close, R.string.selection_select_all, R.string.fileops_action_move, R.string.fileops_action_delete,
    )

    @Test fun songsAt320() { showSongs(320); assertAllReachable(320, songActions) }
    @Test fun songsAt360() { showSongs(360); assertAllReachable(360, songActions) }
    @Test fun songsAt411() { showSongs(411); assertAllReachable(411, songActions) }
    @Test fun songsAt360WithDoubleText() { showSongs(360, 2f); assertAllReachable(360, songActions) }
    @Test fun songsAt320WithDoubleText() { showSongs(320, 2f); assertAllReachable(320, songActions) }

    @Test fun aWideBarNeedsNoMenu() {
        showSongs(600)
        assertAllReachable(600, songActions)
        compose.onNodeWithContentDescription(app.getString(R.string.cd_more_options)).assertDoesNotExist()
    }

    @Test fun editTagsWorksFromTheMenuAt360() {
        showSongs(360)
        compose.onNodeWithContentDescription(app.getString(R.string.cd_more_options)).performClick()
        compose.onNodeWithText(app.getString(R.string.tag_edit_action)).performClick()
        assertEquals(ids, edited)
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(R.string.tag_edit_action)).assertDoesNotExist()
    }

    @Test fun filesAt320WithDoubleText() {
        show(320, 2f) { FileSelectionBar(SelectionState(ids), onSelectAll = {}, onRename = {}, onMove = { moved = true }, onDelete = {}) }
        assertAllReachable(320, fileActions)
    }
}

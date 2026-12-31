package de.yurtemre.sonora.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.notes.LinerNote
import de.yurtemre.sonora.ui.sheets.LinerNoteDialog
import de.yurtemre.sonora.ui.sheets.NoteEdit
import de.yurtemre.sonora.ui.sheets.PlaylistSelectorSheet
import de.yurtemre.sonora.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Dialogs and editor sheets end in the same buttons, in the same places, and none is cut off (DESIGN.md §6). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w700dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SonoraDialogTest {
    @get:Rule val compose = createComposeRule()
    private val clicked = mutableListOf<String>()

    private fun action(label: String, enabled: Boolean = true) = DialogAction(label, enabled) { clicked += label }

    private fun showButtons(widthDp: Int, confirm: String, dismiss: String, other: String?, fontScale: Float = 1f) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
            SonoraTheme {
                Box(Modifier.width(widthDp.dp)) { ActionButtons(action(confirm), action(dismiss), other = other?.let { action(it) }) }
            }
        }
    }

    private fun bounds(label: String): DpRect = compose.onNodeWithText(label).getUnclippedBoundsInRoot()

    @Test fun threeActionsShareALineWithTheThirdApart() {
        showButtons(320, "Save", "Cancel", "Delete")
        val (save, cancel, delete) = listOf(bounds("Save"), bounds("Cancel"), bounds("Delete"))
        assertEquals(save.top, cancel.top)
        assertEquals(save.top, delete.top)
        assertEquals(0.dp, delete.left)
        assertEquals(320.dp, save.right)
        assertEquals(8.dp, save.left - cancel.right)
        assertTrue(delete.right < cancel.left)
    }

    @Test fun longLabelsStackInFullWidth() {
        showButtons(264, "Add to the Jam queue", "Stay", "Leave and play")
        val stack = listOf("Add to the Jam queue", "Leave and play", "Stay").map(::bounds)
        stack.forEach { assertEquals(264.dp, it.width) }
        stack.zipWithNext { above, below -> assertTrue("$above then $below", above.bottom <= below.top) }
    }

    @Test fun largeTextStacksTwoActionsToo() {
        showButtons(232, "Restore originals", "Not now", null, fontScale = 2f)
        assertTrue(bounds("Restore originals").bottom <= bounds("Not now").top)
        assertEquals(232.dp, bounds("Not now").width)
    }

    @Test fun everyActionOfADialogWorks() {
        compose.setContent {
            SonoraTheme { SonoraDialog({}, title = {}, confirm = action("Save"), dismiss = action("Cancel"), other = action("Delete")) }
        }
        listOf("Save", "Cancel", "Delete").forEach { compose.onNodeWithText(it).performClick() }
        compose.runOnIdle { assertEquals(listOf("Save", "Cancel", "Delete"), clicked) }
    }

    @Test fun deletingALinerNoteAsksFirst() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val note = NoteEdit.Existing(LinerNote(id = 1, songId = 1, positionMs = 83_000, text = "Solo", createdAtMs = 0))
        compose.setContent { SonoraTheme { LinerNoteDialog(note, { _, _ -> }, onDelete = { clicked += "deleted" }, onDismiss = {}) } }
        fun deletes() = compose.onAllNodesWithText(app.getString(R.string.delete))
        deletes().onFirst().performClick()
        compose.onNodeWithText(app.getString(R.string.notes_delete_title)).assertExists()
        compose.runOnIdle { assertTrue(clicked.isEmpty()) }
        deletes().onLast().performClick()
        compose.runOnIdle { assertEquals(listOf("deleted"), clicked) }
        compose.onNodeWithText(app.getString(R.string.notes_delete_title)).assertDoesNotExist()
    }

    @Test fun aDisabledActionDoesNothing() {
        compose.setContent { SonoraTheme { SonoraDialog({}, title = {}, confirm = action("Save", enabled = false), dismiss = action("Cancel")) } }
        compose.onNodeWithText("Save").assertIsNotEnabled().performClick()
        compose.runOnIdle { assertTrue(clicked.isEmpty()) }
    }

    @Test fun sheetsAreDialogsOnlyWhereThereIsRoom() {
        val sizes = mapOf(
            (411 to 891) to false, // phone
            (891 to 411) to false, // phone held sideways
            (380 to 900) to false, // foldable, closed
            (673 to 841) to true, // foldable, open
            (800 to 1280) to true, // tablet
            (1280 to 800) to true, // tablet or desktop window
            (500 to 900) to false, // narrow desktop window
        )
        sizes.forEach { (size, dialog) -> assertEquals("$size", dialog, sheetsAreDialogs(size.first, size.second)) }
    }

    private fun showSheet() = compose.setContent { SonoraTheme { SonoraSheet({ clicked += "dismissed" }) { Text("In the sheet") } } }

    @Test @Config(qualifiers = "w411dp-h891dp-port-mdpi") fun aPhoneShowsASheet() {
        showSheet()
        compose.onNodeWithText("In the sheet").assertExists()
        compose.onNodeWithTag("sheet_dialog").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi") fun aTabletShowsACentredDialogThatATapBesideItCloses() {
        showSheet()
        val dialog = compose.onNodeWithTag("sheet_dialog").getUnclippedBoundsInRoot()
        assertEquals(560.dp, dialog.width)
        assertEquals(120.dp, dialog.left)
        compose.onNodeWithTag("sheet_dialog").performTouchInput { click(Offset(5f, 5f + height / 2)) }
        compose.runOnIdle { assertTrue("a tap inside closed it", clicked.isEmpty()) }
        compose.onNodeWithTag("sheet_dialog").performTouchInput { click(Offset(-60f, 5f)) }
        compose.runOnIdle { assertEquals(listOf("dismissed"), clicked) }
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi") fun creatingAPlaylistForSeveralSongsClosesTheDialog() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        compose.setContent {
            SonoraTheme {
                PlaylistSelectorSheet(
                    songIds = listOf(1L, 2L), playlists = emptyList(), onAdd = { _, _ -> }, onRemove = { _, _ -> },
                    onCreate = { name, _ -> clicked += name }, onDismiss = { clicked += "closed" },
                )
            }
        }
        compose.onNodeWithText(app.getString(R.string.sheets_selector_new)).performClick()
        compose.onNodeWithText(app.getString(R.string.sheets_dialog_name_label)).performTextInput("Sunday")
        compose.onNodeWithText(app.getString(R.string.sheets_dialog_create)).performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(listOf("Sunday", "closed"), clicked) }
    }

    @Test fun noScreenBuildsItsOwnDialogOrSheet() {
        val sources = File("src/main/kotlin")
        assertTrue(sources.isDirectory)
        val own = sources.walk().filter { it.extension == "kt" && it.name !in setOf("SonoraDialog.kt", "SonoraSheet.kt") }
            .filter { Regex("""\b((Basic)?AlertDialog|ModalBottomSheet)\(""").containsMatchIn(it.readText()) }.map { it.name }.toList()
        assertEquals("Use SonoraDialog, ConfirmDialog or SonoraSheet", emptyList<String>(), own)
    }
}

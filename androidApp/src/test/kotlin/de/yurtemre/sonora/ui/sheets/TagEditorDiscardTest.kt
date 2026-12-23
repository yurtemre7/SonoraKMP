package de.yurtemre.sonora.ui.sheets

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.platform.TagFileAccess
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.theme.SonoraTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** Closing a tag editor (swipe, tap outside, back, Cancel) asks before typed changes are lost, and only then. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
class TagEditorDiscardTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private var dismissed = 0

    @Before fun setUp() = startTestKoin(app)
    @After fun tearDown() = stopKoin()

    private fun str(id: Int) = app.getString(id)
    private fun field(label: Int) = compose.onNode(hasText(str(label)) and hasSetTextAction())

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { SonoraTheme { content() } }
        // All files access is offered once when an editor opens; turn it down.
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(str(R.string.storage_access_not_now))).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(str(R.string.storage_access_not_now)).performClick()
        compose.waitForIdle()
    }

    private fun showBatch() = show { BatchTagEditSheet(listOf(testSong(1, "One"), testSong(2, "Two")), onDismiss = { dismissed++ }) }

    /** A song with a real, writable file behind it (the shared module's fixture). */
    private fun songOnDisk() = File(app.filesDir, "music/tone.mp3").let { file ->
        file.parentFile?.mkdirs()
        File("../shared/src/androidHostTest/resources/tags/tone.mp3").copyTo(file, overwrite = true)
        testSong(1, "One").copy(filePath = file.path)
    }

    private fun showSingle() {
        val song = songOnDisk()
        show { TagEditorSheet(song, onDismiss = { dismissed++ }, onSaved = {}) }
        compose.waitUntil(5_000) { runCatching { field(R.string.sheets_info_title_label).assertIsEnabled() }.isSuccess }
    }

    private fun back() {
        compose.waitForIdle()
        val top = ShadowDialog.getShownDialogs().last { it.isShowing } as ComponentDialog
        compose.runOnUiThread { top.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun swipeAway(tag: String) {
        compose.onNodeWithTag(tag).performTouchInput { swipeDown(startY = top + 5f, endY = bottom, durationMillis = 120) }
        compose.waitForIdle()
    }

    private fun assertAsks() {
        assertEquals("closed without asking", 0, dismissed)
        compose.onNodeWithText("Discard changes?").assertExists()
    }

    private fun keepEditing() = compose.onNodeWithText("Keep editing").performClick().also { compose.waitForIdle() }

    @Test fun batchBackAsksAndKeepEditingKeepsTheText() {
        showBatch()
        field(R.string.sheets_info_genre_label).performTextInput("Jazz")
        back()
        assertAsks()
        keepEditing()
        compose.onNodeWithText("Discard changes?").assertDoesNotExist()
        compose.onNodeWithText("Jazz").assertExists()
        assertEquals(0, dismissed)
    }

    @Test fun batchDiscardCloses() {
        showBatch()
        field(R.string.sheets_info_genre_label).performTextInput("Jazz")
        back()
        assertAsks()
        compose.onNodeWithText("Discard").performClick()
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test fun batchSwipeAsksAndTheSheetStaysUp() {
        showBatch()
        field(R.string.sheets_info_genre_label).performTextInput("Jazz")
        swipeAway("batch_tag_sheet")
        assertAsks()
        keepEditing()
        compose.onNodeWithTag("batch_tag_review").performScrollTo().assertIsEnabled()
        compose.onNodeWithText("Jazz").assertExists()
        // The next attempt asks again.
        swipeAway("batch_tag_sheet")
        assertAsks()
    }

    @Test fun batchWithNothingTypedClosesAtOnceOnBack() {
        showBatch()
        back()
        assertEquals(1, dismissed)
    }

    @Test fun batchWithNothingTypedClosesAtOnceOnSwipe() {
        showBatch()
        swipeAway("batch_tag_sheet")
        assertEquals(1, dismissed)
    }

    @Test fun batchPreviewWithSomethingToWriteStillAsks() {
        val song = songOnDisk()
        show { BatchTagEditSheet(listOf(song), onDismiss = { dismissed++ }) }
        field(R.string.sheets_info_genre_label).performTextInput("Jazz")
        compose.onNodeWithTag("batch_tag_review").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("batch_tag_confirm")).fetchSemanticsNodes().isNotEmpty() }
        back()
        assertAsks()
    }

    @Test fun batchPreviewWithNothingToWriteClosesAtOnce() {
        showBatch() // songs without files: nothing can be written
        field(R.string.sheets_info_genre_label).performTextInput("Jazz")
        compose.onNodeWithTag("batch_tag_review").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("batch_tag_close")).fetchSemanticsNodes().isNotEmpty() }
        back()
        assertEquals(1, dismissed)
    }

    @Test fun singleEditorAsksOnEveryWayOut() {
        showSingle()
        field(R.string.sheets_info_title_label).performTextReplacement("New title")
        back()
        assertAsks(); keepEditing()
        swipeAway("tag_editor_sheet")
        assertAsks(); keepEditing()
        compose.onNodeWithContentDescription("Close sheet").performTouchInput { down(topCenter); up() }
        compose.waitForIdle()
        assertAsks(); keepEditing()
        compose.onNodeWithText(str(R.string.tag_edit_cancel)).performScrollTo().performClick()
        compose.waitForIdle()
        assertAsks(); keepEditing()
        compose.onNodeWithText("New title").assertExists()
    }

    @Test fun singleEditorAsksBeforeLeavingForSettings() {
        showSingle()
        field(R.string.sheets_info_title_label).performTextReplacement("New title")
        compose.onNodeWithText(str(R.string.mb_lookup_open_settings)).performScrollTo().performClick()
        compose.waitForIdle()
        assertAsks()
    }

    @Test fun singleEditorPutBackToWhatItWasClosesAtOnce() {
        showSingle()
        val title = field(R.string.sheets_info_title_label)
        title.performTextInput("x")
        title.performTextReplacement(originalTitle())
        back()
        assertEquals(1, dismissed)
    }

    private fun originalTitle(): String = runBlocking {
        TagFileAccess.open(app, songOnDisk()).tags!!.title
    }
}

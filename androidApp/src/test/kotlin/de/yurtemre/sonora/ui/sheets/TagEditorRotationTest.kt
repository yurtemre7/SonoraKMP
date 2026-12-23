package de.yurtemre.sonora.ui.sheets

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.theme.SonoraTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Rotating the phone recreates the activity: an open tag editor and what was typed in it must survive that. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TagEditorRotationTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    class MenuActivity : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val song = testSong(1, "One").copy(filePath = File(filesDir, "music/tone.mp3").path)
            setContent {
                SonoraTheme {
                    val actions = rememberSongActionsState()
                    val snackbar = remember { SnackbarHostState() }
                    Column {
                        TextButton(onClick = { actions.show(song) }) { Text("open") }
                        SnackbarHost(snackbar)
                    }
                    SongActionsHost(actions, snackbar)
                }
            }
        }
    }

    @After fun tearDown() = stopKoin()

    private val title = hasSetTextAction() and hasText(app.getString(R.string.sheets_info_title_label))

    private fun waitUntilEditable() =
        compose.waitUntil(5_000) { runCatching { compose.onNode(title).assertIsEnabled() }.isSuccess }

    @Test fun typedTagsSurviveRotationAndCanStillBeSaved() {
        startTestKoin(app)
        val file = File(app.filesDir, "music/tone.mp3").apply { parentFile!!.mkdirs() }
        File("../shared/src/androidHostTest/resources/tags/tone.mp3").copyTo(file, overwrite = true)
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, MenuActivity::class.java))
        ActivityScenario.launch(MenuActivity::class.java).use { scenario ->
            compose.onNodeWithText("open").performClick()
            compose.onNodeWithText(app.getString(R.string.tag_edit_action)).performScrollTo().performClick()
            val notNow = app.getString(R.string.storage_access_not_now)
            compose.waitUntilAtLeastOneExists(hasText(notNow), 5_000)
            compose.onNodeWithText(notNow).performClick()
            waitUntilEditable()
            compose.onNode(title).performTextReplacement("Typed title")

            scenario.recreate()

            waitUntilEditable()
            compose.onNodeWithText("Typed title").assertExists()

            // Still known as unsaved: leaving asks first.
            compose.onNodeWithText(app.getString(R.string.tag_edit_cancel)).performScrollTo().performClick()
            compose.onNodeWithText(app.getString(R.string.tag_edit_discard_keep)).performClick()
            compose.onNodeWithText("Typed title").assertExists()

            compose.onNodeWithTag("tag_editor_save").performScrollTo().performClick()
            compose.waitUntilAtLeastOneExists(hasText(app.getString(R.string.tag_edit_saved)), 10_000)
            compose.onNode(title).assertDoesNotExist()
        }
    }
}

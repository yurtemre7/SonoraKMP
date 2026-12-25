package de.yurtemre.sonora.ui.sheets

import android.Manifest
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.files.FileService
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.testing.FakeLibrary
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Undo of a deletion scans the library once, however many songs come back. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class) // the runtime storage permission; no settings page to fake
class SongDeletionUndoTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val songs = (1L..5L).map { id ->
        val file = File(app.filesDir, "music/$id.mp3").apply { parentFile!!.mkdirs(); writeText("audio $id") }
        testSong(id, "Tune $id").copy(filePath = file.path)
    }

    @After fun tearDown() = stopKoin()

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), 60_000)

    @Test fun undoingSeveralSongsScansOnce() {
        startTestKoin(app, songs = songs)
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        val library = GlobalContext.get().get<LibraryRepository>() as FakeLibrary
        compose.setContent {
            SonoraTheme {
                val snackbar = remember { SnackbarHostState() }
                val deletion = rememberSongDeletion(snackbar)
                Column {
                    TextButton(onClick = { deletion.request(songs) }) { Text("delete") }
                    SnackbarHost(snackbar)
                }
            }
        }
        compose.onNodeWithText("delete").performClick()
        waitFor(app.getString(R.string.fileops_delete_confirm))
        compose.onNodeWithText(app.getString(R.string.fileops_delete_confirm)).performClick()
        waitFor(app.getString(R.string.fileops_undo))
        val before = library.syncs
        compose.onNodeWithText(app.getString(R.string.fileops_undo)).performClick()
        waitFor(app.getString(R.string.fileops_trash_restored))

        songs.forEach { assertEquals("audio ${it.id}", File(it.filePath).readText()) }
        assertTrue(runBlocking { GlobalContext.get().get<FileService>().trashed() }.isEmpty())
        assertEquals("library scans", 1, library.syncs - before)
    }
}

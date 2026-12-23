package de.yurtemre.sonora.ui.screens.nowplaying

import android.app.Application
import android.os.Environment
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.scan.FetchedLyricsStore
import de.yurtemre.sonora.shared.scan.HiddenLyricsStore
import de.yurtemre.sonora.shared.scan.LyricsResolver
import de.yurtemre.sonora.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** LIB-28 (D-125): the save action's questions. Nothing is replaced or asked for twice behind the user's back. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SaveLyricsFileTest {
    @get:Rule val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val store = FetchedLyricsStore(File(app.filesDir, "lyrics"))
    private val resolver = LyricsResolver(store, HiddenLyricsStore(File(app.filesDir, "hidden.txt")))
    private val fetched = "[00:01.00]Fetched"

    private fun show(folder: File): File {
        folder.mkdirs()
        val file = File(folder, "a.mp3").apply { writeText("audio") }
        store.save(file.path, fetched)
        val song = Song(id = 1, title = "t", artist = "", album = "", durationMs = 0, filePath = file.path)
        compose.setContent {
            SonoraTheme {
                val host = remember { SnackbarHostState() }
                val save = rememberLyricsFileSaver(store, resolver, rememberCoroutineScope(), host, onSaved = {})
                Column {
                    TextButton(onClick = { save(song) }) { Text("go") }
                    SnackbarHost(host)
                }
            }
        }
        compose.onNodeWithText("go").performClick()
        return file
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), 10_000)

    @Test fun savingMakesTheFileTheSongsLyrics() {
        val song = show(File(app.filesDir, "music"))
        waitFor("Saved as a.lrc")
        assertEquals(fetched, File(song.parentFile, "a.lrc").readText())
        assertFalse(store.has(song.path))
    }

    @Test fun keepingTheExistingFileChangesNothing() {
        val dir = File(app.filesDir, "music").apply { mkdirs() }
        File(dir, "a.lrc").writeText("mine")
        val song = show(dir)
        waitFor("Replace the lyrics file?")
        compose.onNodeWithText("Keep it").performClick()
        compose.waitForIdle()
        assertEquals("mine", File(dir, "a.lrc").readText())
        assertTrue(store.has(song.path))
    }

    @Test fun replacingNeedsTheButton() {
        val dir = File(app.filesDir, "music").apply { mkdirs() }
        File(dir, "a.lrc").writeText("mine")
        show(dir)
        waitFor("Replace the lyrics file?")
        assertEquals("mine", File(dir, "a.lrc").readText())
        compose.onNodeWithText("Replace").performClick()
        waitFor("Saved as a.lrc")
        assertEquals(fetched, File(dir, "a.lrc").readText())
    }

    @Test fun withoutFileAccessTheReasonIsShownFirst() {
        val song = show(File(Environment.getExternalStorageDirectory(), "Music"))
        waitFor("Save lyrics next to your music")
        compose.onNodeWithText("Not now").performClick()
        compose.waitForIdle()
        assertEquals(listOf("a.mp3"), song.parentFile!!.list()!!.toList())
        assertTrue(store.has(song.path))
    }
}

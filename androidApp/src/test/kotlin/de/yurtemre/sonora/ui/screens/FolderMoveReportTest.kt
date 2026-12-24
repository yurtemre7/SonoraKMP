package de.yurtemre.sonora.ui.screens

import android.Manifest
import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.files.FileService
import de.yurtemre.sonora.files.MoveProgress
import de.yurtemre.sonora.shared.fileops.MoveJournalStore
import de.yurtemre.sonora.shared.fileops.MovePlan
import de.yurtemre.sonora.shared.fileops.MoveStep
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.components.SelectionState
import de.yurtemre.sonora.ui.screens.folders.FileSelectionBar
import de.yurtemre.sonora.ui.screens.folders.FolderBrowserRoute
import de.yurtemre.sonora.ui.screens.folders.MoveProgressBar
import de.yurtemre.sonora.ui.theme.SonoraTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** D-136: Folders shows how far a move is and how it ended, also when another screen, or another run of the app, started it. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FolderMoveReportTest {
    @get:Rule(order = 0) val folder = TemporaryFolder()
    @get:Rule(order = 1) val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before fun setUp() {
        startTestKoin(app, listOf(testSong(1, "One"), testSong(2, "Two")))
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    @After fun tearDown() = stopKoin()

    @Test fun anInterruptedMoveIsReportedOnce() {
        val from = folder.newFolder("a"); val to = folder.newFolder("b")
        File(to, "1.mp3").writeText("one"); File(from, "2.mp3").writeText("two")
        val songs = listOf("$from/1.mp3", "$from/2.mp3")
        val koin = GlobalContext.get()
        koin.get<MoveJournalStore>().save("x", MovePlan(songs.map { MoveStep(it, "$to/${File(it).name}") }, emptyList(), songs.toSet()))
        val files = koin.get<FileService>()
        runBlocking { files.settleMoves() }
        compose.setContent { SonoraTheme { FolderBrowserRoute(startPath = "", onBack = {}) } }
        compose.waitUntilAtLeastOneExists(hasText("1 of 2 songs were moved", substring = true), 10_000)
        compose.runOnIdle { assertNull(files.moveReport.value) }
    }

    @Test fun theBarCountsSongs() {
        compose.setContent {
            SonoraTheme {
                Column {
                    MoveProgressBar(MoveProgress(120, 300))
                    FileSelectionBar(SelectionState((1L..300L).toSet()), {}, {}, {}, {})
                }
            }
        }
        compose.onNodeWithText("Moving songs: 120 of 300").assertExists()
    }
}

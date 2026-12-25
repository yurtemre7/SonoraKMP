package de.yurtemre.sonora.ui.screens

import android.app.Application
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.testing.FakeLibrary
import de.yurtemre.sonora.testing.FakePlayback
import de.yurtemre.sonora.testing.MainThreadReads
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.screens.folders.FolderBrowserRoute
import de.yurtemre.sonora.ui.screens.folders.MoveDestinationDialog
import de.yurtemre.sonora.ui.theme.SonoraTheme
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.loadKoinModules
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections

/** Folders reads the whole library to show a folder; that must not happen on the main thread. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class FolderBrowserWorkTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private val counted = MainThreadReads(
        (1..8).flatMap { f -> (1..3).map { testSong(f * 10L + it, "S$f-$it").copy(filePath = "/music/Folder $f/Sub/$it.mp3") } },
    )

    @After fun tearDown() = stopKoin()

    @Test fun showingFoldersDoesNotWalkTheLibraryOnTheMainThread() {
        showBrowser(FakePlayback())
        assertEquals(0, counted.walks)
    }

    @Test fun theFolderActionsUseEverySongInTheFolderAndBelow() {
        val played = Collections.synchronizedList(ArrayList<Pair<String, List<Long>>>())
        showBrowser(object : PlaybackConnection by FakePlayback() {
            override fun playSong(song: Song, list: List<Song>, playlistId: String?) { played += "play ${song.id}" to list.map { it.id } }
            override fun playShuffled(list: List<Song>, playlistId: String?) { played += "shuffle" to list.map { it.id } }
            override fun playNext(songs: List<Song>) { played += "next" to songs.map { it.id } }
            override fun addToQueue(songs: List<Song>) { played += "queue" to songs.map { it.id } }
        })
        val more = compose.onAllNodesWithContentDescription(app.getString(R.string.cd_more_options))
        val folder2 = listOf(21L, 22L, 23L)
        listOf(
            R.string.library_play to ("play 21" to folder2), R.string.library_shuffle to ("shuffle" to folder2),
            R.string.library_play_next to ("next" to folder2), R.string.library_add_to_queue to ("queue" to folder2),
        ).forEachIndexed { i, (label, expected) ->
            more[1].performClick()
            compose.waitUntilAtLeastOneExists(hasText(app.getString(label)), 10_000)
            compose.onNodeWithText(app.getString(label)).performClick()
            compose.waitUntil(10_000) { played.size == i + 1 }
            assertEquals(expected, played.last())
        }
        compose.onNodeWithContentDescription(app.getString(R.string.library_shuffle)).performClick()
        compose.waitUntil(10_000) { played.size == 5 }
        assertEquals("shuffle" to counted.map { it.id }, played.last())
    }

    private fun showBrowser(playback: PlaybackConnection) {
        startTestKoin(app, playback = playback)
        // The fake library hands out copies; the counted list itself has to reach the screen.
        loadKoinModules(module { single<LibraryRepository> { object : LibraryRepository by FakeLibrary(emptyList()) { override val songs = flowOf(counted) } } })
        compose.setContent { SonoraTheme { FolderBrowserRoute(startPath = "", onBack = {}) } }
        compose.waitUntilAtLeastOneExists(hasText("Folder 8"), 10_000)
        compose.waitForIdle()
    }

    @Test fun theMoveDialogDoesNotWalkTheLibraryOnTheMainThread() {
        compose.setContent { SonoraTheme { MoveDestinationDialog(counted, "/music", "/music", onChoose = {}, onOther = {}, onDismiss = {}) } }
        compose.waitUntilAtLeastOneExists(hasText("Folder 1"), 10_000)
        compose.onNodeWithText("Folder 1").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Sub"), 10_000)
        assertEquals(0, counted.walks)
    }
}

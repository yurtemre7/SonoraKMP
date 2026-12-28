package de.yurtemre.sonora.ui.screens

import android.app.Application
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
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
import java.util.concurrent.CountDownLatch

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

    @Test fun aSongTappedWhileAFolderIsStillCollectedPlaysLast() {
        val played = Collections.synchronizedList(ArrayList<Int>()) // the size of each list played
        val songs = MainThreadReads(counted + testSong(99, "Loose").copy(filePath = "/music/Loose.mp3"))
        showBrowser(object : PlaybackConnection by FakePlayback() {
            override fun playSong(song: Song, list: List<Song>, playlistId: String?) { played += list.size }
        }, songs)
        val gate = CountDownLatch(1)
        songs.gate = gate
        compose.onNodeWithContentDescription(app.getString(R.string.library_play)).performClick()
        compose.onNodeWithContentDescription("Loose", substring = true).performClick()
        compose.waitForIdle()
        gate.countDown()
        compose.waitUntil(10_000) { played.size == 2 }
        assertEquals("the folder, then the song's own list", listOf(songs.size, 1), played.toList())
    }

    private fun showBrowser(playback: PlaybackConnection, library: List<Song> = counted) {
        startTestKoin(app, playback = playback)
        // The fake library hands out copies; the counted list itself has to reach the screen.
        loadKoinModules(module { single<LibraryRepository> { object : LibraryRepository by FakeLibrary(emptyList()) { override val allSongs = flowOf(library) } } })
        compose.setContent { SonoraTheme { FolderBrowserRoute(startPath = "", onBack = {}) } }
        compose.waitUntilAtLeastOneExists(hasText("Folder 8"), 10_000)
        compose.waitForIdle()
    }

    @Test fun moveHereWaitsForTheFolderThatWasTapped() {
        val chosen = Collections.synchronizedList(ArrayList<String>())
        compose.setContent { SonoraTheme { MoveDestinationDialog(counted, "/music", "/music", onChoose = { chosen += it }, onOther = {}, onDismiss = {}) } }
        compose.waitUntilAtLeastOneExists(hasText("Folder 1"), 10_000)
        val gate = CountDownLatch(1)
        counted.gate = gate
        compose.onNodeWithText("Folder 1").performClick()
        val here = compose.onNodeWithText(app.getString(R.string.fileops_move_here))
        here.assertIsNotEnabled()
        gate.countDown()
        compose.waitUntilAtLeastOneExists(hasText("Sub"), 10_000)
        here.assertIsEnabled().performClick()
        assertEquals(listOf("/music/Folder 1"), chosen.toList())
    }

    @Test fun theMoveDialogDoesNotWalkTheLibraryOnTheMainThread() {
        compose.setContent { SonoraTheme { MoveDestinationDialog(counted, "/music", "/music", onChoose = {}, onOther = {}, onDismiss = {}) } }
        compose.waitUntilAtLeastOneExists(hasText("Folder 1"), 10_000)
        compose.onNodeWithText("Folder 1").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Sub"), 10_000)
        assertEquals(0, counted.walks)
    }
}

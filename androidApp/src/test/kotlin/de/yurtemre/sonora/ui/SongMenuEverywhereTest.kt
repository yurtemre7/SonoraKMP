package de.yurtemre.sonora.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.navigation3.runtime.NavKey
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.QueueItemUi
import de.yurtemre.sonora.playback.api.QueueUiState
import de.yurtemre.sonora.shared.library.SmartListKind
import de.yurtemre.sonora.testing.FakePlayback
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.navigation.albumKeyOf
import de.yurtemre.sonora.ui.screens.browse.GenreDecadeRoute
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeSearchPanel
import de.yurtemre.sonora.ui.screens.home.dashboard.SearchResults
import de.yurtemre.sonora.ui.screens.nowplaying.RelatedView
import de.yurtemre.sonora.ui.screens.nowplaying.UpNextView
import de.yurtemre.sonora.ui.screens.recent.RecommendedRoute
import de.yurtemre.sonora.ui.screens.smartlist.SmartListRoute
import de.yurtemre.sonora.ui.theme.SonoraTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** UI-14: a long-press on a song opens the same menu on every song list, and "Select" selects where it is offered. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SongMenuEverywhereTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val now = testSong(1, "Now").copy(artist = "A", genre = "Jazz", dateAddedMs = 1)
    private val tune = testSong(2, "Tune").copy(artist = "A", genre = "Jazz", dateAddedMs = 1)
    private val base = FakePlayback(current = now).apply {
        queue.value = QueueUiState(listOf(QueueItemUi(10, now), QueueItemUi(11, tune)), 0)
    }
    private val removed = mutableListOf<Long>()
    private val playback = object : PlaybackConnection by base {
        override fun removeFromQueue(entryUid: Long) { removed += entryUid }
    }
    private val opened = mutableListOf<NavKey>()

    @Before fun setUp() = startTestKoin(app, songs = listOf(now, tune), playback = playback)
    @After fun tearDown() = stopKoin()

    private fun show(content: @Composable () -> Unit) = compose.setContent { SonoraTheme { content() } }

    /** A song row reads "title, artist, duration" as one description. */
    private val row = hasContentDescription("Tune", substring = true)

    private fun openMenu() {
        compose.waitUntilAtLeastOneExists(row, 5_000)
        compose.onNode(row).performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitUntilAtLeastOneExists(hasText(app.getString(R.string.sheets_actions_info)), 5_000)
        listOf(R.string.sheets_actions_play_next, R.string.sheets_actions_go_to_album, R.string.fileops_action_delete)
            .forEach { compose.onNodeWithText(app.getString(it)).assertExists() }
    }

    private fun tap(label: Int) = compose.onNodeWithText(app.getString(label)).performScrollTo().performClick()

    private fun selectFromMenu() {
        openMenu()
        tap(R.string.home2_select)
        compose.waitUntilAtLeastOneExists(hasText(app.resources.getQuantityString(R.plurals.selection_count, 1, 1)), 5_000)
    }

    @Test fun homeSearch() {
        show {
            HomeSearchPanel(
                query = "tune", results = SearchResults("tune", listOf(tune)), play = { _, _, _ -> }, playback = playback,
                onQueryChange = {}, onClose = {}, onNavigate = { opened += it },
            )
        }
        openMenu()
        tap(R.string.sheets_actions_go_to_album)
        compose.runOnIdle { assertEquals(listOf<NavKey>(albumKeyOf(tune)), opened) }
    }

    @Test fun homeSearchConfirmsAnAddToTheQueue() {
        show {
            HomeSearchPanel(
                query = "tune", results = SearchResults("tune", listOf(tune)), play = { _, _, _ -> }, playback = playback,
                onQueryChange = {}, onClose = {}, onNavigate = {},
            )
        }
        openMenu()
        compose.onNodeWithText(app.getString(R.string.sheets_actions_add_to_queue)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(app.getString(R.string.sheets_actions_snack_queued, "Tune")), 5_000)
    }

    @Test fun genres() {
        show { GenreDecadeRoute(onBack = {}, onNavigate = {}) }
        compose.waitUntilAtLeastOneExists(hasText("Jazz"), 5_000)
        compose.onNodeWithText("Jazz").performClick()
        selectFromMenu()
    }

    @Test fun related() {
        show { RelatedView(song = now, onPlay = { _, _ -> }, onOpenAlbum = { opened += albumKeyOf(it) }, onOpenArtist = {}, snackbarHostState = SnackbarHostState()) }
        openMenu()
        tap(R.string.sheets_actions_go_to_album)
        compose.runOnIdle { assertEquals(listOf<NavKey>(albumKeyOf(tune)), opened) }
    }

    @Test fun upNextAlsoOffersRemoveFromQueue() {
        show { UpNextView(SnackbarHostState(), onOpenAlbum = {}, onOpenArtist = {}) }
        openMenu()
        tap(R.string.up_next_remove)
        compose.runOnIdle { assertEquals(listOf(11L), removed) }
    }

    @Test fun selectWorksInRecommended() {
        show { RecommendedRoute(onBack = {}) }
        selectFromMenu()
    }

    @Test fun selectWorksInSmartLists() {
        show { SmartListRoute(SmartListKind.NeverPlayed.key, onBack = {}) }
        selectFromMenu()
    }
}

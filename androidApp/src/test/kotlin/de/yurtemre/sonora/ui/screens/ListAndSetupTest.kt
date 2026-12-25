package de.yurtemre.sonora.ui.screens

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.QueueItemUi
import de.yurtemre.sonora.playback.api.QueueUiState
import de.yurtemre.sonora.shared.library.SmartListKind
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.SyncOutcome
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.testing.FakeLibrary
import de.yurtemre.sonora.testing.FakePlayback
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.screens.folders.FolderBrowserRoute
import de.yurtemre.sonora.ui.screens.folders.MoveDestinationDialog
import de.yurtemre.sonora.ui.screens.nowplaying.UpNextView
import de.yurtemre.sonora.ui.screens.onboarding.OnboardingScreen
import de.yurtemre.sonora.ui.screens.onboarding.finishSetup
import de.yurtemre.sonora.ui.screens.smartlist.SmartListRoute
import de.yurtemre.sonora.ui.theme.SonoraTheme
import org.junit.After
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** App review U-6, U-7, U-9 and U-10: lists that start where they should, a setup that never gets stuck, and what TalkBack hears. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class ListAndSetupTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @After fun tearDown() = stopKoin()

    private fun text(id: Int) = app.getString(id)
    private fun show(content: @Composable () -> Unit) = compose.setContent { SonoraTheme { content() } }

    // U-6: 40 folders, "Folder 30" holds 40 more.
    private val tree: List<Song> = (1..40).flatMap { f ->
        val folder = "/music/Folder %02d".format(f)
        if (f == 30) (1..40).map { testSong(1000L + it, "S$it").copy(filePath = "$folder/Inner %02d/s.mp3".format(it)) }
        else listOf(testSong(f.toLong(), "T$f").copy(filePath = "$folder/t.mp3"))
    }

    @Test fun anOpenedFolderStartsAtItsTopAndGoingUpReturnsToTheSamePlace() {
        startTestKoin(app, songs = tree)
        show { FolderBrowserRoute(startPath = "", onBack = {}) }
        compose.waitUntilAtLeastOneExists(hasText("Folder 01"), 10_000)
        compose.onNode(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performScrollToNode(hasText("Folder 30"))
        compose.onNodeWithText("Folder 30").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Inner", substring = true), 5_000)
        compose.onNodeWithText("Inner 01").assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntilAtLeastOneExists(hasText("Folder", substring = true) and hasText("30", substring = true), 5_000)
        compose.onNodeWithText("Folder 30").assertIsDisplayed()
    }

    @Test fun theMoveDialogAlsoStartsEachFolderAtItsTop() {
        show { MoveDestinationDialog(tree, "/music", "/music", onChoose = {}, onOther = {}, onDismiss = {}) }
        compose.waitUntilAtLeastOneExists(hasText("Folder 01"), 10_000)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Folder 30"))
        compose.onNodeWithText("Folder 30").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Inner", substring = true), 10_000)
        compose.onNodeWithText("Inner 01").assertIsDisplayed()
    }

    // U-7: refused for good, Android 12 and older answers at once and shows no dialog.
    @Test @Config(sdk = [30]) fun setupOffersTheSettingsAfterMusicAccessWasRefusedOnOldAndroid() = refusedMusicAccess()

    @Test fun setupOffersTheSettingsAfterMusicAccessWasRefused() = refusedMusicAccess()

    private fun refusedMusicAccess() {
        startTestKoin(app)
        val refusing = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                    @Suppress("UNCHECKED_CAST")
                    val result = if (input is Array<*>) input.associate { it as String to false } else false
                    dispatchResult(requestCode, result as O)
                }
            }
        }
        show { CompositionLocalProvider(LocalActivityResultRegistryOwner provides refusing) { OnboardingScreen(onFinished = {}) } }
        compose.onNodeWithContentDescription(text(R.string.onboarding_next)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(text(R.string.onboarding_permissions_allow)), 5_000)
        compose.onNodeWithText(text(R.string.gate_permission_open_settings)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.onboarding_permissions_allow)).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.gate_permission_open_settings)).performScrollTo().assertIsDisplayed()
    }

    // U-23
    @Test fun theFirstScanGoesOnWhenThePhoneIsTurned() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var scanned = false
        val library = object : LibraryRepository by FakeLibrary(emptyList()) {
            override suspend fun sync(): SyncOutcome {
                gate.await()
                scanned = true
                return SyncOutcome.Success(1, 0, emptyMap())
            }
        }
        startTestKoin(app)
        val settings = GlobalContext.get().get<SettingsRepository>()
        var told = false
        val screen = launch(Dispatchers.Default) {
            finishSetup(settings, library, name = " Nina ", folderPath = "/music", folderUri = null)
            told = true
        }
        withTimeout(5_000) { settings.settings.first { it.onboardingCompleted } }
        screen.cancel() // the activity is gone
        gate.complete(Unit)
        screen.join()
        assertTrue(scanned)
        assertFalse(told)
        assertEquals("Nina", settings.settings.first().userName)
    }

    // U-9
    @Test fun theLastSongInUpNextCanBeScrolledClearOfTheButtons() {
        val items = (1L..40L).map { QueueItemUi(it, testSong(it, "Song $it")) }
        val playback = FakePlayback(current = items[0].song).apply { queue.value = QueueUiState(items, 0, canUndoQueueChange = true) }
        startTestKoin(app, songs = items.map { it.song }, playback = playback)
        show { UpNextView(SnackbarHostState(), onOpenAlbum = {}, onOpenArtist = {}) }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(items.lastIndex)
        val row = compose.onNodeWithContentDescription("Song 40", substring = true).getBoundsInRoot()
        val topButton = compose.onNodeWithContentDescription(text(R.string.up_next_restore_previous)).getBoundsInRoot()
        assertTrue("last row ends at ${row.bottom}, buttons start at ${topButton.top}", row.bottom <= topButton.top)
    }

    // U-10
    @Test fun aSongOnlySaysWhetherItIsSelectedWhileSelecting() {
        val now = testSong(1, "Now").copy(dateAddedMs = 1)
        val tune = testSong(2, "Tune").copy(dateAddedMs = 1)
        startTestKoin(app, songs = listOf(now, tune), playback = FakePlayback(current = now))
        show { SmartListRoute(SmartListKind.NeverPlayed.key, onBack = {}) }
        val rows = listOf("Now", "Tune").map { hasContentDescription(it, substring = true) }
        compose.waitUntilAtLeastOneExists(rows[1], 5_000)
        rows.forEach { compose.onNode(it).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected)) }
        val playing = text(R.string.cd_now_playing)
        compose.onNode(rows[0]).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, playing))

        compose.onNode(rows[1]).performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitUntilAtLeastOneExists(hasText(text(R.string.home2_select)), 5_000)
        compose.onNodeWithText(text(R.string.home2_select)).performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(rows[1] and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected), 5_000)
        compose.onNode(rows[1]).assertIsSelected()
        // A state text of its own would replace "Not selected", so the playing song says it in its name instead.
        compose.onNode(rows[0]).assertIsNotSelected()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
            .assert(hasContentDescription(playing, substring = true))
    }
}

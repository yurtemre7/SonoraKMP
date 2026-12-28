package de.yurtemre.sonora.ui.screens.podcasts

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.HomeStyle
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PodcastRepository
import de.yurtemre.sonora.shared.settings.RememberedPositionStore
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.testing.FakePlayback
import de.yurtemre.sonora.testing.RecordingPlayback
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.navigation.Library
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.navigation.Podcasts
import de.yurtemre.sonora.ui.navigation.SonoraAppShell
import de.yurtemre.sonora.ui.theme.SonoraTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** LIB-34 in the app: the reminder, the section and the ways between it and the library. */
@OptIn(ExperimentalMaterial3WindowSizeClassApi::class, ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-port")
class PodcastsScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val playback = RecordingPlayback(FakePlayback())
    private val minute = 60_000L
    private val songs = listOf(
        testSong(1, "Short tune"),
        testSong(2, "Long episode").copy(durationMs = 40 * minute, dateAddedMs = 2),
        testSong(3, "Live set").copy(durationMs = 70 * minute, dateAddedMs = 3),
    )
    private lateinit var stack: NavBackStack<NavKey>
    private val podcasts get() = GlobalContext.get().get<PodcastRepository>()
    private val library get() = GlobalContext.get().get<LibraryRepository>()

    @Before fun setUp() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
        startTestKoin(app, songs, playback, podcasts = true)
        runBlocking { GlobalContext.get().get<SettingsRepository>().setHomeStyle(HomeStyle.Page) }
    }

    @After fun tearDown() = stopKoin()

    private fun show(home: Boolean = false, tab: LibraryTab = LibraryTab.Songs, at: NavKey? = null) {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                SonoraTheme {
                    stack = if (at == null) rememberNavBackStack(Library) else rememberNavBackStack(Library, at)
                    SonoraAppShell(WindowSizeClass.calculateFromSize(DpSize(411.dp, 891.dp)), tab, startOnHome = home, backStack = stack)
                }
            }
        }
    }

    private fun text(id: Int, vararg args: Any) = app.getString(id, *args)
    private fun plural(id: Int, n: Int) = app.resources.getQuantityString(id, n, n)
    private fun row(title: String) = hasContentDescription(title, substring = true) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)
    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, 10_000)
    private fun gone(matcher: SemanticsMatcher) = compose.waitUntilDoesNotExist(matcher, 10_000)
    private fun tap(label: String) { waitFor(hasText(label)); compose.onNodeWithText(label).performClick() }
    private fun ids(): Pair<Set<Long>, Set<Long>> = runBlocking {
        library.songs.first().mapTo(HashSet()) { it.id } to library.podcasts.first().mapTo(HashSet()) { it.id }
    }
    private fun waitForIds(songs: Set<Long>, podcasts: Set<Long>) {
        runCatching { compose.waitUntil(10_000) { ids() == songs to podcasts } }
        assertEquals(songs to podcasts, ids())
    }

    @Test fun theLibraryRemindsAndLeadsToTheListThatEndsTheReminder() {
        show()
        waitFor(hasText(plural(R.plurals.podcasts_notice_title, 2)))
        waitFor(row("Short tune"))
        compose.onNode(row("Live set")).assertDoesNotExist()
        tap(text(R.string.podcasts_notice_check))
        waitFor(row("Live set"))
        waitFor(row("Long episode"))
        compose.runOnIdle { assertEquals(Podcasts, stack.last()) }
        compose.waitUntil(10_000) { runBlocking { podcasts.toRemind.first() }.isEmpty() }
    }

    @Test fun homeRemindsTooAndLaterHidesIt() {
        show(home = true)
        waitFor(hasText(plural(R.plurals.podcasts_notice_title, 2)))
        tap(text(R.string.podcasts_notice_later))
        gone(hasText(plural(R.plurals.podcasts_notice_title, 2)))
        assertEquals(setOf(1L) to setOf(2L, 3L), ids())
    }

    @Test fun aSongGoesBackToTheLibraryAndUndoBringsItBack() {
        show(at = Podcasts)
        waitFor(row("Live set"))
        compose.onNodeWithContentDescription(text(R.string.podcasts_check_song_cd, "Live set")).performClick()
        waitForIds(setOf(1, 3), setOf(2))
        waitFor(hasText(plural(R.plurals.podcasts_snack_library, 1)))
        tap(text(R.string.podcasts_undo))
        waitForIds(setOf(1), setOf(2, 3))
        waitFor(hasContentDescription(text(R.string.podcasts_check_song_cd, "Live set")))
    }

    @Test fun confirmingAllEndsTheQuestion() {
        show(at = Podcasts)
        tap(text(R.string.podcasts_check_all))
        gone(hasText(text(R.string.podcasts_check_title)))
        waitFor(row("Live set"))
        assertEquals(setOf(1L) to setOf(2L, 3L), ids())
    }

    @Test fun aShortSongMovesHereFromItsMenu() {
        show()
        waitFor(row("Short tune"))
        compose.onNode(row("Short tune")).performSemanticsAction(SemanticsActions.OnLongClick)
        waitFor(hasText(text(R.string.podcasts_move_here)))
        compose.onNodeWithText(text(R.string.podcasts_move_here)).performScrollTo().performClick()
        waitForIds(emptySet(), setOf(1, 2, 3))
        waitFor(hasText(plural(R.plurals.podcasts_snack_here, 1)))
        // The library is empty now, but not without a way to what was moved.
        waitFor(hasText(text(R.string.podcasts_title)) and hasClickAction())
    }

    @Test fun aRowSaysWhatIsLeftAndPlaysTheList() {
        GlobalContext.get().get<RememberedPositionStore>().remember(songs[1].filePath, 30 * minute)
        show(at = Podcasts)
        waitFor(hasContentDescription("10m left", substring = true) and row("Long episode"))
        compose.onNode(row("Long episode")).performClick()
        compose.runOnIdle {
            assertEquals(2L, playback.calls.single().first?.id)
        }
    }

    @Test fun anEmptySectionSaysHowItFills() {
        runBlocking { podcasts.choose(songs.map { it.filePath }, podcast = false) }
        show(at = Podcasts)
        waitFor(hasText(text(R.string.podcasts_empty_title)))
    }
}

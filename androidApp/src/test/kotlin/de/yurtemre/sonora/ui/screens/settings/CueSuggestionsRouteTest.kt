package de.yurtemre.sonora.ui.screens.settings

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.db.PlayEventEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.library.cue.CueRange
import de.yurtemre.sonora.shared.repo.api.CueRepository
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.screens.settings.library.CueSuggestionsRoute
import de.yurtemre.sonora.ui.theme.SonoraTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings › Cleanup and files › Suggested cue points (D-122): rows, nudge, Accept, Accept all marked and the empty state. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CueSuggestionsRouteTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before fun setUp() = startTestKoin(app, songs = listOf(testSong(1, "Long intro"), testSong(2, "Other intro"), testSong(3, "No skips")))
    @After fun tearDown() = stopKoin()

    private fun skips(songId: Long, vararg positions: Long) = runBlocking {
        val db = GlobalContext.get().get<SonoraDatabase>()
        positions.forEach {
            db.playEventDao().insert(
                PlayEventEntity(songId = songId, startedAtMs = 1, endedAtMs = 2, playedMs = it, endPositionMs = it, reason = 1),
            )
        }
    }

    private fun userCues() = runBlocking { GlobalContext.get().get<CueRepository>().userCues.first() }

    private fun show() = compose.setContent { SonoraTheme { CueSuggestionsRoute(onBack = {}) } }

    private fun waitFor(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun nudgeThenAcceptStoresTheNudgedStart() {
        skips(1, 9_000, 10_000, 11_000)
        show()
        waitFor(app.getString(R.string.cue_review_start, "0:10"))
        compose.onNode(hasContentDescription(app.getString(R.string.cue_review_later_desc, "Long intro"))).performClick()
        waitFor(app.getString(R.string.cue_review_start, "0:12"))
        compose.onNodeWithTag("cue_review_accept_1").performClick()
        compose.waitUntil(5_000) { userCues() == mapOf(1L to CueRange(12_000, null)) }
        // The row leaves after the save completes; wait for it rather than asserting at once.
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("cue_review_row_1")).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun acceptAllMarkedUsesEachRowsStart() {
        skips(1, 9_000, 10_000, 11_000)
        skips(2, 20_000, 21_000, 22_000)
        show()
        waitFor(app.getString(R.string.cue_review_start, "0:21"))
        compose.onNode(hasContentDescription(app.getString(R.string.cue_review_mark_desc, "Long intro"))).performClick()
        compose.onNode(hasContentDescription(app.getString(R.string.cue_review_mark_desc, "Other intro"))).performScrollTo().performClick()
        compose.onNodeWithTag("cue_review_accept_marked").performClick()
        compose.waitUntil(5_000) {
            userCues() == mapOf(1L to CueRange(10_000, null), 2L to CueRange(21_000, null))
        }
    }

    @Test fun noSkipsShowsTheEmptyState() {
        show()
        waitFor(app.getString(R.string.cue_review_empty_subtitle))
    }
}

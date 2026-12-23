package de.yurtemre.sonora.ui.screens.settings

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.screens.settings.library.SettingsLibraryRoute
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

/** Settings › Library: every row sits under the heading it belongs to. The screen is tall enough to lay out all rows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h4000dp-mdpi")
class SettingsLibraryHeadingsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before fun setUp() = startTestKoin(app, songs = listOf(testSong(1, "One")))
    @After fun tearDown() = stopKoin()

    @Test fun rowsAreGroupedUnderHeadings() {
        compose.setContent { SonoraTheme { SettingsLibraryRoute(onBack = {}) } }
        compose.waitForIdle()
        val headings = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).fetchSemanticsNodes()
            .mapNotNull { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("")?.let { it to n.positionInRoot.y } }
            .sortedBy { it.second }

        val rows = listOf(
            R.string.settings_library_exclude_folder, R.string.settings_library_min_length, R.string.settings_library_nomedia,
            R.string.settings_hidden_songs_title,
            R.string.settings_library_artist_delims, R.string.settings_library_artist_exceptions, R.string.settings_library_genre_split,
            R.string.settings_formatting_title, R.string.settings_local_artist_images,
            R.string.batch_lyrics_title, R.string.settings_lyrics_restore_title,
            R.string.settings_stats_title, R.string.ledger_title, R.string.settings_duplicates_title,
            R.string.album_batch_title, R.string.cue_review_title,
            R.string.settings_all_files_title, R.string.settings_file_diag_title, R.string.fileops_trash_title,
            R.string.settings_library_cue_scan, R.string.settings_library_cue_single_file, R.string.settings_library_m3u_relative,
        )
        val grouped = rows.groupBy({ id ->
            val y = compose.onNodeWithText(app.getString(id), useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
            headings.lastOrNull { it.second < y }?.first
        }, { it })
        assertEquals(
            mapOf(
                "Exclusions" to rows.subList(0, 4),
                "Titles, artists and genres" to rows.subList(4, 9),
                "Lyrics" to rows.subList(9, 11),
                "Statistics and cleanup" to rows.subList(11, 16),
                "Files" to rows.subList(16, 19),
                "CUE sheets and M3U" to rows.subList(19, 22),
            ),
            grouped,
        )
    }
}

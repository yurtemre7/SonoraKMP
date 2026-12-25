package de.yurtemre.sonora.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.decode.DataSource
import de.yurtemre.sonora.R
import de.yurtemre.sonora.testing.CompositionCounter
import de.yurtemre.sonora.testing.FakeCover
import de.yurtemre.sonora.testing.FakeCovers
import de.yurtemre.sonora.ui.theme.SonoraTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Covers in lists: no typographic sleeve is built for a cover that loads, only for one that is missing or fails. */
@OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class AlbumArtTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val covers = FakeCovers(app)
    private val results get() = covers.results
    private val runs = CompositionCounter()

    @Before fun setUp() = SingletonImageLoader.setUnsafe(covers.loader)

    @After fun tearDown() {
        runs.close()
        SingletonImageLoader.reset()
    }

    private fun waitForResults(count: Int) {
        compose.waitForIdle()
        runCatching { compose.waitUntil(10_000) { results.size >= count } }.onFailure { throw AssertionError("loaded: $results, covers ${runs.of("AlbumArt")}, sleeves ${runs.of("PlaceholderArt")}", it) }
        compose.waitForIdle()
    }

    @Test fun aCoverThatLoadsBuildsNoLetteredSleeve() {
        var shown by mutableStateOf(1)
        compose.setContent {
            SonoraTheme { Column { repeat(shown) { AlbumArt(FakeCover("cover"), "Midnight", Modifier.size(72.dp), decorative = true) } } }
        }
        waitForResults(1)
        val fromFile = runs.of("PlaceholderArt")
        runs.reset()
        compose.runOnIdle { shown = 5 }
        waitForResults(5)
        assertEquals(List(4) { DataSource.MEMORY_CACHE.name }, results.drop(1))
        assertEquals("placeholders for 1 cover from the file and 4 from memory", listOf(0, 0), listOf(fromFile, runs.of("PlaceholderArt")))
    }

    @Test fun aMissingOrBrokenCoverShowsTheSleeve() {
        compose.setContent {
            SonoraTheme {
                Column {
                    AlbumArt(null, "Missing", Modifier.size(120.dp), decorative = true)
                    AlbumArt(FakeCover("gone", gone = true), "Broken", Modifier.size(120.dp))
                }
            }
        }
        compose.onNodeWithText("Missing").assertExists()
        compose.waitUntilAtLeastOneExists(hasText("Broken"), 10_000)
        waitForResults(1)
        compose.onNodeWithText("Broken").assertExists()
        // The title on the sleeve is what TalkBack reads; a description as well would say it twice.
        compose.onNodeWithContentDescription(app.getString(R.string.cd_album_art, "Broken")).assertDoesNotExist()
    }

    @Test fun theSleeveGoesWhenTheNextSongHasACover() {
        var model by mutableStateOf(FakeCover("gone", gone = true))
        compose.setContent { SonoraTheme { AlbumArt(model, "Midnight", Modifier.size(120.dp), decorative = true) } }
        waitForResults(1)
        compose.waitUntilAtLeastOneExists(hasText("Midnight"), 10_000)
        compose.runOnIdle { model = FakeCover("cover") }
        waitForResults(2)
        compose.waitUntilDoesNotExist(hasText("Midnight"), 10_000)
    }
}

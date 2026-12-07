package de.yurtemre.sonora.ui

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.centerLeft
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.notes.NoteTick
import de.yurtemre.sonora.shared.model.SeekbarStyle
import de.yurtemre.sonora.ui.components.WavySeekBar
import de.yurtemre.sonora.ui.screens.settings.privacy.SettingsPrivacyRoute
import de.yurtemre.sonora.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Render smoke tests: the seek bar with liner-note markers and a static settings page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ComposeSmokeTest {
    @get:Rule val compose = createComposeRule()
    private val res = ApplicationProvider.getApplicationContext<Application>().resources

    private fun seekBar(markers: List<NoteTick>, onMarkerClick: (Long) -> Unit = {}) = compose.setContent {
        SonoraTheme {
            WavySeekBar(
                positionMs = 30_000, durationMs = 120_000, isPlaying = false, onSeek = {},
                style = SeekbarStyle.Flat, markers = markers, onMarkerClick = onMarkerClick,
            )
        }
    }

    @Test fun seekBarShowsTheMarkerStripOnlyWhenThereAreMarkers() {
        seekBar(listOf(NoteTick(1L, 0.25f), NoteTick(2L, 0.75f), NoteTick(3L, 0.9f)))
        compose.onNodeWithContentDescription(res.getString(R.string.seek_bar_label)).assertExists()
        compose.onNodeWithContentDescription(res.getString(R.string.notes_ticks_description, 3)).assertExists()
    }

    @Test fun seekBarWithoutMarkersHasNoStrip() {
        seekBar(emptyList())
        compose.onNodeWithContentDescription(res.getString(R.string.seek_bar_label)).assertExists()
        compose.onNodeWithContentDescription(res.getString(R.string.notes_ticks_description, 0)).assertDoesNotExist()
    }

    @Test fun tappingTheStripNextToATickReportsItsNote() {
        var clicked: Long? = null
        seekBar(listOf(NoteTick(7L, 0f))) { clicked = it }
        compose.onNodeWithContentDescription(res.getString(R.string.notes_ticks_description, 1))
            .performTouchInput { click(centerLeft) }
        compose.runOnIdle { assertEquals(7L, clicked) }
    }

    @Test fun privacySettingsPageRendersItsCardsAndBackWorks() {
        var backs = 0
        compose.setContent { SonoraTheme { SettingsPrivacyRoute(onBack = { backs++ }) } }
        // the large top bar can compose the title twice (expanded and collapsed), so count instead of requiring one
        assertTrue(compose.onAllNodesWithText(res.getString(R.string.settings_privacy_title)).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodesWithText(res.getString(R.string.settings_perm_audio_title)).fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithContentDescription(res.getString(R.string.nav_back)).performClick()
        compose.runOnIdle { assertEquals(1, backs) }
    }
}

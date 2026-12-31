package de.yurtemre.sonora.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.SongEffectsStatus
import de.yurtemre.sonora.ui.screens.nowplaying.sheets.SongEffectsSection
import de.yurtemre.sonora.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The card in the Effects sheet that saves effects for one song (PLAY-33): what it says and offers in each state. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SongEffectsSectionTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private var status by mutableStateOf(SongEffectsStatus.None)
    private val calls = mutableListOf<String>()

    private fun shown(id: Int) = compose.onNodeWithText(app.getString(id))

    @Test fun eachStateOffersWhatMakesSense() {
        compose.setContent {
            SonoraTheme { SongEffectsSection(status, alwaysWins = false, onSave = { calls += "save" }, onReset = { calls += "reset" }) }
        }
        shown(R.string.effects_song_none).assertIsDisplayed()
        shown(R.string.effects_song_reset).assertDoesNotExist()
        shown(R.string.effects_song_save).performClick()

        status = SongEffectsStatus.Saved
        shown(R.string.effects_song_saved).assertIsDisplayed()
        shown(R.string.effects_song_save).assertDoesNotExist()
        shown(R.string.effects_song_reset).performClick()

        status = SongEffectsStatus.Changed
        shown(R.string.effects_song_save_changes).performClick()

        status = SongEffectsStatus.QueueWins
        shown(R.string.effects_song_queue_wins).assertIsDisplayed()
        shown(R.string.effects_song_save).assertIsDisplayed()

        status = SongEffectsStatus.SameAsQueue
        shown(R.string.effects_song_same_as_queue).assertIsDisplayed()
        shown(R.string.effects_song_save).assertDoesNotExist()
        shown(R.string.effects_song_reset).assertIsDisplayed()
        assertEquals(listOf("save", "reset", "save"), calls)
    }
}

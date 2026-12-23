package de.yurtemre.sonora.lyrics

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.screens.settings.library.ActiveRun
import de.yurtemre.sonora.ui.theme.SonoraTheme
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BatchLyricsRowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val run = LyricsRun("r", total = 300, position = 12, found = 5)
    private val taps = mutableListOf<String>()

    private fun show(run: LyricsRun, waiting: Boolean) = compose.setContent {
        SonoraTheme { ActiveRun(run, "Song title", waiting, { taps += "stop" }, { taps += "try" }, { taps += "mobile" }) }
    }

    private fun text(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
    private fun tap(id: Int) = compose.onNodeWithText(text(id)).performClick()
    private fun assertAbsent(id: Int) = compose.onAllNodesWithText(text(id)).assertCountEquals(0)

    @Test
    fun aPauseSaysWhenItGoesOnAndOffersTryNow() {
        val until = 1_766_500_000_000
        show(run.copy(pausedUntilMs = until), waiting = true)
        val time = BatchLyricsText.time(compose.activity, until)
        compose.onNodeWithText(text(R.string.batch_lyrics_paused, time), substring = true).assertExists()
        compose.onNodeWithText("12 / 300", substring = true).assertExists()
        tap(R.string.lyrics_try_now)
        assertEquals(listOf("try"), taps)
        assertAbsent(R.string.batch_lyrics_use_mobile_data)
    }

    @Test
    fun waitingForWifiOffersMobileData() {
        show(run, waiting = true)
        compose.onNodeWithText(text(R.string.batch_lyrics_waiting_wifi), substring = true).assertExists()
        tap(R.string.batch_lyrics_use_mobile_data)
        assertEquals(listOf("mobile"), taps)
        assertAbsent(R.string.lyrics_try_now)
    }

    @Test
    fun aWorkingRunShowsTheSongAndStop() {
        show(run, waiting = false)
        compose.onNodeWithText("Song title", substring = true).assertExists()
        tap(R.string.batch_lyrics_stop)
        assertEquals(listOf("stop"), taps)
        assertAbsent(R.string.batch_lyrics_use_mobile_data)
    }

    @Test
    fun theSummarySaysWhyARunEnded() {
        val res = compose.activity.resources
        LyricsRunEnd.entries.map { BatchLyricsText.summary(res, run.copy(end = it, failed = 2)) }.let { all ->
            assertEquals(all.size, all.toSet().size)
            assertTrue(all.all { "5" in it && "2" in it })
        }
    }
}

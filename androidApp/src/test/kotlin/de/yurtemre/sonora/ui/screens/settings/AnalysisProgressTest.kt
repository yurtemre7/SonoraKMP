package de.yurtemre.sonora.ui.screens.settings

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.loudness.LibraryAnalysis.Run
import de.yurtemre.sonora.shared.audio.loudness.ScanPace
import de.yurtemre.sonora.shared.db.ScanCounts
import de.yurtemre.sonora.ui.screens.settings.library.AnalysisProgress
import de.yurtemre.sonora.ui.theme.SonoraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AnalysisProgressTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test fun saysWhatItDoesAndWhyItDoesNotGoOn() {
        val some = ScanCounts(total = 10, waiting = 3, failed = 2, waitingMs = 12 * 60_000)
        compose.setContent {
            SonoraTheme {
                Column {
                    AnalysisProgress(some, Run.Running, listOf("Freaks", "Lava"), ScanPace.Speed(24.3, 4.0), automatic = true)
                    AnalysisProgress(some, Run.Running, emptyList(), null, automatic = true)
                    AnalysisProgress(some, Run.WaitsForCharger, emptyList(), null, automatic = true)
                    AnalysisProgress(some, Run.None, emptyList(), null, automatic = false)
                    AnalysisProgress(ScanCounts(4, 0, 0), Run.None, emptyList(), null, automatic = true)
                }
            }
        }
        listOf(R.string.analysis_state_running, R.string.analysis_state_charger, R.string.analysis_state_paused, R.string.analysis_state_done)
            .forEach { compose.onNodeWithText(app.getString(it)).assertExists() }
        compose.onNodeWithText("Analysing 2 songs at once").assertExists()
        compose.onNodeWithText("Freaks · Lava").assertExists()
        compose.onNodeWithText("24 songs per minute · about 3 min left").assertExists()
        compose.onNodeWithText(app.getString(R.string.analysis_speed_unknown)).assertExists()
        compose.onNodeWithText("4 of 4 analysed").assertExists()
    }
}
